# FitFolio — Phase 1 Production Security & Privacy Audit

- **Scope:** Phase 1 Complete Codebase (`:app`, `:core:model`, `:core:scoring`, `:core:database`, `:core:ml`, `:core:ui`, `:feature:wardrobe`, `:feature:morningfeed`, Gradle/ProGuard/Manifest/Repo configs)
- **Milestones Signed:** Milestone 1A (`#21`, `#31`), Milestone 1B (`#41`), Milestone 1C (`#56`), Milestone 1D & Phase 1 Final Sign-Off (`PASSED`)
- **Auditor:** `security-auditor`
- **Status:** **PASSED — 0 Open Violations**

---

## 1. Executive Summary

FitFolio implements a 100% offline-first, local-only Android architecture with strict device-bound storage, scoped permissions, adversarial backup/restore validation, EXIF-stripped cutout persistence, and Release R8 hardening. Across Milestones 1A–1D, all security requirements were verified at source level, initial audit findings (`#37`, `#52`) were remediated by module owners and re-audited (`#38`, `#54`, `#55`), and final Milestone 1D + Phase 1 checks confirmed zero open security or privacy violations.

---

## 2. Manifest, Backup Exclusions & Permissions

| Control | Status | Verified Evidence |
| --- | --- | --- |
| Android Auto Backup disabled | PASS | `app/src/main/AndroidManifest.xml:12-14` (`android:allowBackup="false"`, explicit `dataExtractionRules` & `fullBackupContent`) |
| Cloud backup & device transfer exclusions | PASS | `app/src/main/res/xml/backup_rules.xml:2-7`, `app/src/main/res/xml/data_extraction_rules.xml:2-15` (excludes `database`, `cutouts/`, `models/`, `sharedpref`) |
| Cleartext network traffic disabled | PASS | `app/src/main/AndroidManifest.xml:20` (`android:usesCleartextTraffic="false"`) |
| Minimal runtime permissions | PASS | `app/src/main/AndroidManifest.xml:4-8` (`CAMERA` permission + `android.hardware.camera` `required="false"` only; **zero** `READ_MEDIA_IMAGES`, external storage, location, `RECORD_AUDIO`, or `INTERNET`) |
| Exported surface restricted | PASS | `app/src/main/AndroidManifest.xml:22-40` (`MainActivity` launcher only `exported="true"`; `FileProvider` `exported="false"`, `grantUriPermissions="true"`) |
| Scoped `FileProvider` paths | PASS | `app/src/main/res/xml/file_paths.xml:2-9` (`<files-path name="cutouts" path="cutouts/" />`, `<cache-path name="camera_temp" path="camera_temp/" />`) |
| Library manifests empty | PASS | `core/database/src/main/AndroidManifest.xml:2`, `core/ml/src/main/AndroidManifest.xml:2`, `core/ui/src/main/AndroidManifest.xml:2`, `feature/wardrobe/src/main/AndroidManifest.xml:2`, `feature/morningfeed/src/main/AndroidManifest.xml:2` (`<manifest />` only) |

---

## 3. Private Storage, EXIF Stripping & Ingestion Hardening

| Control | Status | Verified Evidence |
| --- | --- | --- |
| App-private directory layout | PASS | `core/database/src/main/kotlin/com/fitfolio/core/database/storage/StoragePaths.kt:10-58` (`filesDir/cutouts`, `noBackupFilesDir/models`, `databasesDir`, `cacheDir/camera_temp`, `cacheDir/restore_staging`; zero external/shared storage) |
| Canonical cutout path containment | PASS | `core/database/src/main/kotlin/com/fitfolio/core/database/storage/CutoutPathValidator.kt:9-46` (`^[A-Za-z0-9_-]{1,64}\.webp$`, rejects `/`, `\`, `..`, NUL, enforces canonical directory prefix) |
| Scoped camera temp URI & auto-cleanup | PASS | `core/ml/src/main/kotlin/com/fitfolio/core/ml/capture/CameraTempFileHelper.kt:14-89` (canonical containment in `camera_temp/`, `${packageName}.fileprovider`, verified `deleteIfOwnedTempUri`, 1h stale sweep) |
| EXIF orientation bake + GPS/device/timestamp strip | PASS | `core/ml/src/main/kotlin/com/fitfolio/core/ml/ingestion/GarmentIngestionProcessor.kt:125-234` (reads `TAG_ORIENTATION` via stream, rotates pixels upright, writes fresh WebP via `Bitmap.compress`, leaving zero EXIF metadata chunks) |
| Single `Mutex`, OOM bounds & `Bitmap.recycle()` | PASS | `GarmentIngestionProcessor.kt:41,49-108,125-178` (`pipelineMutex`, `inJustDecodeBounds` + `inSampleSize <= 1024px`, `ARGB_8888`, `CutoutPathValidator` checks inside `try/finally`, bitmaps recycled & temp URI deleted in `finally`) |
| ML Kit session lifecycle cleanup | PASS | `core/ml/src/main/kotlin/com/fitfolio/core/ml/segmentation/MlKitForegroundSegmenter.kt:19-37` (`segmenter.close()` in `finally`) |
| Safe color mask bounds check | PASS | `core/ml/src/main/kotlin/com/fitfolio/core/ml/color/CielabColorExtractor.kt:153-260` (`isNearBackground` bounds-checks `nx in 0 until width` and `ny in 0 until height`) |
| Offline-only cutout image loading | PASS | `core/ui/src/main/kotlin/com/fitfolio/core/ui/components/CutoutImage.kt:35-45,52-90`, `core/ui/build.gradle.kts:79` (validates via `CutoutPathValidator.resolveCutoutFile` before Coil `File` request; no `coil-okhttp`) |

---

## 4. Camera Denied-State UX, Photo Picker & Input Validation

| Control | Status | Verified Evidence |
| --- | --- | --- |
| Zero-permission System Photo Picker | PASS | `feature/wardrobe/src/main/kotlin/com/fitfolio/feature/wardrobe/add/AddGarmentScreen.kt:127-133,193-197` (`ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)` `ImageOnly`) |
| Graceful Camera permission denied UX | PASS | `core/ui/src/main/kotlin/com/fitfolio/core/ui/components/CameraPermissionDeniedCard.kt:36-133`, `AddGarmentScreen.kt:135-184,497-510` (handles retry rationale & permanent denial with Photo Picker fallback + package-scoped `ACTION_APPLICATION_DETAILS_SETTINGS`) |
| Mid-capture back lock & orphan cutout cleanup | PASS | `AddGarmentScreen.kt:186-206,300-303`, `feature/wardrobe/src/main/kotlin/com/fitfolio/feature/wardrobe/add/AddGarmentViewModel.kt:68-136,357-407` (blocks Back while `isCapturingPhoto || stage == PROCESSING`; tracks/deletes `pendingCaptureFile` and `unsavedCutoutPaths` on fail/discard/exit/`onCleared()`) |
| Garment attribute bounds & text sanitization | PASS | `feature/wardrobe/src/main/kotlin/com/fitfolio/feature/wardrobe/add/AddGarmentContract.kt:56-88,141-144`, `AddGarmentViewModel.kt:254-267`, `feature/wardrobe/src/main/kotlin/com/fitfolio/feature/wardrobe/detail/GarmentDetailViewModel.kt:61-70,142-153` (`sanitizeGarmentNameInput` strips ISO control chars and caps `80` chars; `stockCount` coerced `1..10`; `formality` coerced `1..5`) |
| Bounded offline weather context | PASS | `core/ui/src/main/kotlin/com/fitfolio/core/ui/components/OutfitActionHelper.kt:95-112` (clamps `tempC` `-20.0..50.0` and `precipProb` `0.0..100.0` locally) |

---

## 5. Room 3 Parameterization & Adversarial ZIP Backup/Restore

| Control | Status | Verified Evidence |
| --- | --- | --- |
| Parameterized Room 3 DAOs only | PASS | `core/database/src/main/kotlin/com/fitfolio/core/database/dao/{GarmentDao,ItemPairDao,OutfitLogDao,TripPackDao,UserColorProfileDao,WeatherCacheDao}.kt` (all operations use `@Query`/`@Upsert`/`@Insert`; zero `@RawQuery`, `rawQuery`, or `execSQL`) |
| Repository path containment & atomic writes | PASS | `core/database/src/main/kotlin/com/fitfolio/core/database/repository/RoomWardrobeRepository.kt:65-101,144-147,215,294,349` (immediate transactions, `CutoutPathValidator` check on upsert/delete, lexicographical `PairEdge.canonicalKey`) |
| WAL checkpoint complete-or-fallback lock | PASS | `core/database/src/main/kotlin/com/fitfolio/core/database/FitFolioDatabaseManager.kt:45-108` (`PRAGMA wal_checkpoint(TRUNCATE)` verifies `busy == 0L && checkpointedPages >= logPages`, falling back to close/reopen; `withExclusiveDatabaseReset` advances `generation`) |
| Zip-Slip, collision & whitelist guards | PASS | `core/database/src/main/kotlin/com/fitfolio/core/database/backup/BackupRestoreManager.kt:188-218,260-272` (rejects directories, `\`, `/`, `..`, NUL, non-whitelisted entries, unsafe cutout names, case-insensitive duplicates via `Locale.ROOT`, file collisions, canonical prefix escapes) |
| Streaming zip-bomb byte & entry caps | PASS | `BackupRestoreManager.kt:187-190,220-234`, `core/database/src/main/kotlin/com/fitfolio/core/database/backup/BackupManifest.kt:17-43` (counts decompressed stream bytes ignoring `ZipEntry.size`; `maxEntries=5000`, `maxManifestBytes=1MB`, `maxDbBytes=64MB`, `maxCutoutBytes=10MB`, `maxTotalUncompressedBytes=256MB`) |
| Strict JSON manifest & SHA-256 verification | PASS | `BackupRestoreManager.kt:45-49,274-315,481-487` (`ignoreUnknownKeys = false`, `explicitNulls = true`, strict regexes, constant-time `MessageDigest.isEqual`) |
| Staged SQLite schema, trigger & 2nd-order guards | PASS | `BackupRestoreManager.kt:317-399` (SQLite magic header, `PRAGMA integrity_check == "ok"`, `PRAGMA user_version` `1..SCHEMA_VERSION`, forbids `trigger`/`view`, required tables present, `isNull()` checks, second-order `CutoutPathValidator.resolveCutoutFile`, canonical pair key check) |
| Atomic rollback-safe DB/cutout swap | PASS | `BackupRestoreManager.kt:401-457` (snapshots live DB/cutouts to rollback dir and restores on swap error) |
| SAF-only UI, overwrite prompt & error redaction | PASS | `feature/wardrobe/src/main/kotlin/com/fitfolio/feature/wardrobe/di/WardrobeFeatureModule.kt:60-84`, `feature/wardrobe/src/main/kotlin/com/fitfolio/feature/wardrobe/backup/BackupRestoreScreen.kt:54-82,263-289`, `BackupRestoreViewModel.kt:88-188` (`CreateDocument`/`OpenDocument` streams only, destructive `AlertDialog`, busy `BackHandler`, `mapSafeError` never exposes stack traces/SQLite errors/paths) |

---

## 6. Release Build Hardening, Logcat Hygiene & Workspace Hygiene

| Control | Status | Verified Evidence |
| --- | --- | --- |
| Release R8 minification & resource shrinking | PASS | `app/build.gradle.kts:32-39,52-57,65-68` (`isMinifyEnabled = true`, `isShrinkResources = true`, `abortOnError = true`; `testOptions` JUnit Platform edit `#80` leaves release/lint blocks intact) |
| ProGuard Log stripping & Nav3 key keep rules | PASS | `app/proguard-rules.pro:3-33` (`-assumenosideeffects` strips `Log.v/d/i/isLoggable`; preserves Kotlinx Serialization & all `@Serializable` `FitFolioNavKey` routes in `com.fitfolio.navigation`) |
| All Nav3 keys consolidated & wired | PASS | `app/src/main/kotlin/com/fitfolio/navigation/FitFolioNavKeys.kt:9-28`, `app/src/main/kotlin/com/fitfolio/navigation/FitFolioNavHost.kt:44-122` (all 6 keys in `com.fitfolio.navigation`, zero placeholders remaining) |
| Pure-JVM domain & scoring isolation | PASS | `core/model/build.gradle.kts`, `core/scoring/build.gradle.kts` (`kotlin.jvm` only; regex sweep confirms zero `android.*`, `androidx.*`, or `java.io.File` imports) |
| Zero sensitive Logcat or forbidden constructs | PASS | Project-wide `Select-String` sweep across `app`, `core/*`, `feature/*` `src/main` (`*.kt`/`*.xml`) and test trees found **0** prohibited patterns (`android.util.Log`, `println(`, `printStackTrace`, `@RawQuery`/`rawQuery`/`execSQL`, `READ_MEDIA_IMAGES`, storage/location/internet permissions, `allowBackup="true"`, `usesCleartextTraffic="true"`) |
| Debug test manifest scoped to debug only | PASS | `feature/wardrobe/build.gradle.kts:85`, `feature/morningfeed/build.gradle.kts:84` (`debugImplementation(libs.compose.ui.test.manifest)` only) |
| Gradle wrapper & `.gitignore` hygiene | PASS | `gradle/wrapper/gradle-wrapper.properties:3,5` (`https`, `validateDistributionUrl=true`); `.gitignore:10-36,47-52,73-87` + `git status --short --untracked-files=all` / `git check-ignore -v` confirm `.kotlin/`, `.gradle/`, `**/build/`, `local.properties`, keystores/keys/certs (`*.jks`, `*.keystore`, `*.p12`, `*.pem`, `*.der`, `*.key`, `secrets.properties`, `keystore.properties`), local DB/cutout/temp dirs (`*.db*`, `*.sqlite*`, `cutouts/`, `camera_temp/`, `restore_staging/`), and `.fleet/` are excluded while `gradle/wrapper/gradle-wrapper.jar` and `core/database/schemas/com.fitfolio.core.database.FitFolioDatabase/1.json` remain tracked |

---

## 7. Security Test Verification & Final QA Gate (`#83`)

- **Step 1D Final QA Gate (`#83`, `qa-verifier`):** `.\gradlew.bat :core:model:test :core:scoring:test testDebugUnitTest lintDebug assembleDebug --no-daemon --console=plain` reported `BUILD SUCCESSFUL` with **67/67 tests passed** across all 8 modules, **0 lint errors / 0 lint warnings**, and `app/build/outputs/apk/debug/app-debug.apk` built cleanly (no physical/emulator device attached via `adb.exe devices -l`).
- **Inspected Security Test Coverage (`20` Kotlin test files across `core/*/src/test`, `feature/*/src/test`, `app/src/test`):**
  - `core/database/src/test/kotlin/com/fitfolio/core/database/BackupRestoreManagerTest.kt` (`#46` / `#83`): adversarial tests covering Zip-Slip traversal, zip-bomb streaming size/entry limits, SHA-256 tamper rejection, SQLite header/trigger/version validation, and canonical pair enforcement.
  - `core/ml/src/test/kotlin/com/fitfolio/core/ml/GarmentIngestionProcessorTest.kt:122-160`: verifies EXIF `TAG_MAKE`, `TAG_MODEL`, `TAG_GPS_LATITUDE`, and `TAG_GPS_LONGITUDE` are stripped from saved WebP cutouts, pixels are rotated upright, and `camera_temp/` source files are deleted in `finally`.
  - `core/ui/src/test/kotlin/com/fitfolio/core/ui/CutoutImagePathSafetyTest.kt:16-33`: verifies `resolveSafeCutoutFile` blocks `../`, `/`, `\`, NUL, non-`.webp`, and missing cutout files.
  - `feature/wardrobe/src/test/kotlin/com/fitfolio/feature/wardrobe/Wardrobe1DViewModelsTest.kt:166-227` & `Wardrobe1DScreensTest.kt:195-229`: verifies SAF `BackupRestoreViewModel` / `BackupRestoreScreen` destructive overwrite prompt and redacted error handling (`BackupSecurityException`, `BackupValidationException`, `IOException` never expose raw paths or SQLite internals).
  - `app/src/test/kotlin/com/fitfolio/navigation/FitFolioNavKeysTest.kt:10-23`: verifies Kotlinx Serialization round-trip across all 6 `FitFolioNavKey` routes.

---

## 8. Remediation Log (Milestones 1A–1D)

1. **Milestone 1A (`#21` -> `#31`):** Verified `gradle-wrapper.jar` SHA-256/manifest, `local.properties` git-ignore exclusion, manifest hardening, and `:core:model`/`:core:scoring` pure-JVM isolation.
2. **Milestone 1B (`#37` -> `#38` -> `#41`):**
   - `FitFolioDatabaseManager.kt:45-86`: Updated `withCheckpointLock` to verify `busy == 0L && checkpointedPages >= logPages` and cleanly close/reopen when WAL checkpoint is busy/incomplete.
   - `BackupRestoreManager.kt:194,215-217,344-358,373-388`: Added case-insensitive entry duplicate detection, target file collision guard, `PRAGMA user_version` range validation, SQLite trigger/view rejection, and `isNull()` column guards.
3. **Milestone 1C (`#52` -> `#54`, `#55` -> `#56`):**
   - `GarmentIngestionProcessor.kt:55-64,100-107`: Moved `CutoutPathValidator` validation inside `try/finally` so owned `camera_temp/` URIs are always cleaned immediately.
   - `AddGarmentScreen.kt:186-206,300-303` & `AddGarmentViewModel.kt:68-136,357-407`: Locked Back navigation during `isCapturingPhoto || stage == PROCESSING` and tracked/deleted pending capture files + unsaved cutouts on discard/exit/`onCleared()`.
   - `AddGarmentContract.kt:56-62,141-144` & `AddGarmentViewModel.kt:254-262`: Added `sanitizeGarmentNameInput` (ISO control strip + 80-char bound).
4. **Milestone 1D (`#62` -> `#72` -> `#80` / `#83` -> Final Confirmation):** Verified `CielabColorExtractor.kt` edge-fringe mask safety, `:core:ui`, `:feature:wardrobe`, `:feature:morningfeed`, `:app` Nav3 routes, SAF-only backup/restore UI + error redaction, ProGuard `FitFolioNavKey` keep rules, `#80` `app/build.gradle.kts` `testOptions` update, and `#83` test suite hygiene.

---

**Signed:** `security-auditor` — **Final Phase 1 Security & Privacy Sign-Off PASSED** (QA Gate `#83` verified; 0 violations remaining).

# Release hardening — updated December 2026

## Latest verification — Release hardening pass (items 2–7 + top pill condensation + CI + tablet smoke/profile)

- **309 local unit & Robolectric tests across 40 suites passed** (`testDebugUnitTest`, 0 skipped, 0 failures) and **`lintDebug`**, **`lintRelease`**, **`assembleDebug`**, **`assembleDebugAndroidTest`**, **`assembleRelease`**, and **`bundleRelease` all succeeded** with 0 lint errors.
- **`-PrequireReleaseSigning=true` fail-fast signing guard verified:** `assembleRelease -PrequireReleaseSigning=true` fails immediately when upload keystore credentials are absent, while unsigned `assembleRelease` continues to succeed when secrets are omitted.
- **GitHub Actions CI run [`48813286156`](https://github.com/Strongfabandrepair/ZoomArt-Android/actions/runs/48813286156) (commit `773d861`) passed all 3 jobs:** `verify` (`4m37s` — unit tests, `lintDebug`/`lintRelease`, debug/test/release APKs and `.aab`), `device-smoke (26)` (`2m37s`, 10 emulator instrumentation tests on Android 8.0), and `device-smoke (36)` (`2m39s`, 10 emulator instrumentation tests on Android 16).
- **Physical USB Samsung tablet `connectedDebugAndroidTest` passed** across two full consecutive runs (`11:37` and `11:47` on 11 December 2026) covering all 10 `DeviceSmokeTest` checks (including `hybridHudLagoonPuckAndBrushStudioSmokeTest`) and both `DrawingFrameProfileTest` workloads (`hardwareCanvasPanZoomProfile` and `mixedDualTextureGlazeProfile`).
- **Hardening & feature additions verified in this pass:**
  - **UI pill patch (`condense_top_pill.patch`):** Condensed the top dock strip in `MainActivity` to remove duplicate controls already exposed via Lagoon / Left Brush Palette / Brush Puck.
  - **Item 2 (Process-death durability):** Copy-on-write snapshot capture, CRC32 write-ahead `SessionJournal` for strokes/shapes/smudges, crash-recovery backup promotion, and `DurabilityFaultInjectionTest` (7 fault-injection tests).
  - **Item 3 (Resumable archive jobs & cleanup):** Persistent `ArchiveJobManager` queue backed by `ArchiveJobService` (`BIND_JOB_SERVICE`), Studio progress/retry/cancel banner, conservative orphan-asset cleanup, and `ArchiveJobTest` (4 tests).
  - **Item 4 (Dense drawing performance):** Synchronized bounded LRUs for tinted grain shaders (`48`) and soft-dab radial gradients (`128`), allocation-free `StrokeIndex.queryVisibleLevelSet`, bounded 512x512 `RetainedTileCache` (`8–24 MiB` with exact blend/glaze/clipping/alpha-lock bypass), `DenseRenderingPerformanceTest` (4 tests), and `DrawingFrameProfileTest.mixedDualTextureGlazeProfile()`.
  - **Item 5 (Localization & accessibility):** Extracted UI/studio copy into `strings_studio.xml`, added complete Spanish (`values-es`), French (`values-fr`), and Arabic RTL (`values-ar`) translations (458 strings + 2 arrays at 100% key/placeholder parity), added `ExploreByTouchHelper` / `AccessibilityDelegateCompat` delegates across custom Canvas views (`LagoonMenuView`, `BrushPuckView`, `DynamicsCurveView`, `ActiveOpacityTrackView`), enforced 48dp touch targets and WCAG AA >= 4.5:1 text contrast, and verified with `AccessibilityAndLocalizationTest` (7 tests including `fontScale = 2.0f`).
  - **Item 6 (Multi-window & phone matrix):** Added `FloatingPanel.reclampToParent()`, `OverlayLayer.reclampHudWidgets()` / `onSizeChanged()`, full `MainActivity` `onSaveInstanceState` / `restoreUiState` / `onMultiWindowModeChanged` + SAF flush, `DeviceSmokeTest.hybridHudLagoonPuckAndBrushStudioSmokeTest()`, and `MultiWindowPhoneMatrixTest` (11 tests across phone/split/tablet/RTL viewports, recreation, IME insets, and SAF pause).
  - **Item 7 (Release signing & CI pipeline):** Added optional `keystore.properties` / `ZOOMART_UPLOAD_*` signing config, strict `lint` release checks, `-PrequireReleaseSigning=true` guard, `keystore.properties.example`, secret ignores in `.gitignore`, and `.github/workflows/android.yml` (`workflow_dispatch`, concurrency, direct `sdkmanager` Android SDK 36 setup, optional base64 keystore decode).

## Earlier verification — Sketchbook hybrid UI & Custom Brush Studio snapshot

- **277 local unit & Robolectric tests passed** (`testDebugUnitTest`) and **`assembleDebug` succeeded** with zero compilation errors or test failures.
- New automated regression coverage (`HybridStudioTest`, updated `GlassPanelTest`) verifies:
  - All 25 built-in Sketchbook brush presets (including Copic Blending Marker `glazeMode`) and lossless `BrushPresetCodec` JSON round-trips.
  - Cubic Bezier `DynamicsCurve` evaluation endpoints, monotonicity, and response profiles (`SOFT_TOUCH`, `FIRM_PRESS`, `S_CURVE`).
  - `PredictiveStrokeEngine` levels 1–5 smoothing and straight-line / circle shape recognition.
  - `DrawingGuideState` projection across Straight Ruler, Ellipse Guide, French Curve, and Perspective Grid.
  - 16-axis radial symmetry stroke generation and single-step atomic Undo.
  - All 11 `LayerBlend` modes plus undoable `alphaLock` / `clippingMask` persistence in `DocumentCodec`.
  - `LagoonMenuView` 6-wedge hit-testing (normal bottom-left and mirrored bottom-right) and outside-arc touch passthrough.
  - `BrushPuckView` horizontal size scrub + center preview HUD callback, vertical opacity scrub, center-tap eraser toggle, and Color Puck Hue/Saturation/Luminance scrubbing.
  - Fullscreen UI toggle keeping `LagoonMenuView` accessible, compact/RTL layouts (`CompactLayoutTest`), bundled offline User Guide (`UserGuideTest`), and infinite-zoom `Camera` level promotion/reset.
- **Not yet rerun on this snapshot:** Physical tablet instrumentation smoke tests, `assembleRelease` / `bundleRelease`, `lintDebug` / `lintRelease`, and dense-scene hardware frame profiling with dual-texture studio brushes. Earlier device runs below remain historical baselines.

## Earlier verification — workspace preview and drawing-aid snapshot (30 October 2026)

- **267 local tests and nine isolated Galaxy Tab S9 FE / Android 16 smoke tests passed**, with debug/release APK assembly and debug lint.
- Regression coverage included thumbnail cache refresh, worker-based rendering, symmetry grouping/Undo/Redo/cancellation/locks, axis overlap, stabilization modes and toolbar recreation.
- Tablet UI checks covered studio cards, toolbar collapse/expand, Drawing aids navigation and PNG framing preview. Private captures remain excluded from Git.

## Earlier verification — specialty brush snapshot

- **259 local tests passed**, including distinct stamp silhouettes, save/reopen rendering, calligraphy caps, stabilizer geometry and permanent panel dismissal across delayed restore.
- Debug and optimized release APK assembly and debug lint passed.

## Implemented hardening foundations

- Autosave and pause saves capture detached document snapshots and coalesce revisions on one process-wide writer. Serialization and disk work run off the UI thread. A flushed sibling temporary file is atomically moved over the previous document; a failed replacement preserves the old file and reports failure. Activity recreation can restore the latest queued revision.
- Your studio provides named checkpoints, rename, duplicate, open, recoverable trash and restore. Existing recovery backups appear in the library. Portable `.zoomart` ZIP archives include document JSON and referenced image assets. Imports stage and validate before publishing, rewrite asset paths, and roll back staged assets on failure. Export selection survives activity recreation.
- Document loading checks numeric bounds, IDs, parent graphs, level references, duplicate JSON keys, nesting, points, object counts and relative asset paths. Limits: 64 MiB document/entry, 256 MiB decompressed archive, 10,000 archive entries, 4,096 levels, depth 512, 512 layers, 200,000 objects and 1,000,000 sampled points. These are resource safeguards, not an unlimited document promise.
- Bookmark interpolation uses logarithmic magnification and decimal coordinates relative to a common ancestor. Regression coverage includes flights below 180 nested levels, beyond usable root-space Double precision. Same-level extreme scale ratios calculate in Double before returning local Float values.
- System cancellation, activity pause and drawing-view detachment cancel unfinished gestures. Eraser fragments and selection transforms roll back without adding history entries. Eraser transactions retain their original target layer.
- `OverlayLayer` preserves strict gesture isolation between the full-bleed canvas and all 7 `FloatingPanel` shells plus the 4 hybrid HUD overlays (`LeftBrushPaletteView`, `BrushPuckView`, `LagoonMenuView`, `BrushStudioModal`).
- Compile/target SDK 36, AGP 8.9.2, Gradle 9.7.1. Release code/resource shrinking enabled. CI builds debug/release APKs, AABs, lint, and defines API 26/36 emulator smoke jobs.

## Drawing frame profile (Galaxy Tab S9 FE — 11 December 2026 vs. historical baseline)

Deterministic stroke grids rendered on Galaxy Tab S9 FE (`connectedDebugAndroidTest`) during 6-second pan/zoom sweeps (`ZoomArtFrames`) and the software render probe (`ZoomArtReview`). Measurements are diagnostic hardware profiles (not pass/fail frame-time gates).

### Historical pre-tiling baseline (Android 16)

| Workload | Initial median / p95 | After cache and culling changes |
|---|---|---|
| 1,000 strokes / 40,000 points | 12.73 / 17.77 ms | 11.97 / 15.16 ms |
| 10,000 strokes / 400,000 points | 3,170 / 3,299 ms | 114.24 / 130.55 ms (repeat: 149.55 / 167.94 ms) |

### Current tiled & LRU pipeline (two consecutive USB tablet runs, 11 December 2026)

| Workload | Run 1 (`11:37`) p50 / p95 | Run 2 (`11:47`) p50 / p95 | Telemetry notes (`missedMetrics = 0`) |
|---|---|---|---|
| `1,000` strokes / `40,000` pts (software cached probe) | cold `267.32 ms` · `1.69 / 1.91 ms` | cold `269.88 ms` · `1.84 / 2.05 ms` | Warm software cache sub-2.1 ms p95 |
| `1,000` strokes / `40,000` pts (hardware pan/zoom) | `12.86 / 70.92 ms` | `9.64 / 65.18 ms` | `448 / 450` frames (`26 / 36` > 16.7 ms; sub-threshold `RetainedTileCache` direct draw) |
| `10,000` strokes / `400,000` pts (hardware pan/zoom) | `6.46 / 18.38 ms` | `8.88 / 12.48 ms` | `261 / 275` frames (`14 / 12` > 16.7 ms; ~15–18× faster p50 vs. 114–150 ms baseline) |
| `1,000` mixed dual-texture/glaze strokes | `5.59 / 10.23 ms` | `5.90 / 10.40 ms` | `268 / 270` frames · `3,895 / 3,930` tile hits, `203` misses |
| `5,000` mixed dual-texture/glaze strokes | `8.74 / 1,168.45 ms` | `8.37 / 1,162.35 ms` | `72 / 73` frames · `4,834 / 4,884` tile hits, `299` misses |

With `RetainedTileCache`, bounded shader/gradient LRUs, and allocation-free `StrokeIndex.queryVisibleLevelSet`, steady-state 10,000-stroke pan/zoom drops from `114.24–149.55 ms` to `6.46–8.88 ms` p50 (`12.48–18.38 ms` p95), and 1,000 mixed dual-texture/glaze strokes sustain `~5.6–5.9 ms` p50 / `~10.2–10.4 ms` p95 with zero missed metrics. Synchronous cold tile rasterization across quantized zoom-scale bucket transitions still produces p95 spikes (`~65–71 ms` on 1,000 direct strokes and `~1.16 s` on 5,000 mixed dual-texture/glaze strokes) that future background/budgeted tile rasterization can smooth out.

## Remaining release work (external / manual)

All automated checks — `309` local unit tests, `lintDebug`/`lintRelease`, signed-guard/release APK & `.aab` builds, GitHub Actions CI run [`48813286156`](https://github.com/Strongfabandrepair/ZoomArt-Android/actions/runs/48813286156) (`verify`, `device-smoke (26)`, `device-smoke (36)`), and USB Samsung tablet `connectedDebugAndroidTest` — are green. What remains is manual QA or release-key provisioning:

1. **Manual S Pen & physical phone ergonomic pass:** Install debug/release builds on Samsung tablet and a physical phone (`./gradlew installDebug`) to manually spot-check Lagoon flick ergonomics, Brush Puck scrubbing, Custom Brush Studio scrolling, split-screen transitions, and `5,000`-stroke heavy dual-texture zoom feel (plus future async/budgeted tile warmup if smoother zoom transitions are desired on 5,000+ mixed-brush documents).
2. **Upload signing provisioning & Play internal track:** Configure production upload keystore secrets (`ZOOMART_UPLOAD_KEYSTORE_BASE64`, `ZOOMART_UPLOAD_STORE_PASSWORD`, `ZOOMART_UPLOAD_KEY_ALIAS`, `ZOOMART_UPLOAD_KEY_PASSWORD` in GitHub Actions or local `keystore.properties` via `keystore.properties.example`) and complete Play internal-track signed upgrade testing.

## Repeat local verification

Use JDK 17 and Android SDK 36:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug assembleDebugAndroidTest assembleRelease bundleRelease lintDebug lintRelease --console=plain
adb -s DEVICE_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s DEVICE_SERIAL install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s DEVICE_SERIAL shell am instrument -w com.example.zoomart.test/androidx.test.runner.AndroidJUnitRunner
```

References: [Android 16 setup](https://developer.android.com/about/versions/16/setup-sdk), [AGP/API compatibility](https://developer.android.com/build/releases/about-agp), [Android 16 behavior changes](https://developer.android.com/about/versions/16/behavior-changes-16).

# Release hardening — updated December 2026

## Latest verification — Customizable HUD, Quick Tools & Async Zoom Tiling (PR branch `feat/hud-customization-and-async-zoom-tiling`)

- **326 local unit & Robolectric tests across 42 suites passed** (`testDebugUnitTest`, 0 skipped, 0 failures, 0 errors), and **`lintDebug`** (0 errors), **`lintRelease`** (0 errors), **`assembleDebug`**, **`assembleDebugAndroidTest`**, **`assembleRelease`**, and **`bundleRelease` all succeeded** with zero lint errors.
- **`-PrequireReleaseSigning=true` guard verified:** Running `assembleRelease -PrequireReleaseSigning=true` without signing credentials fails fast (exit code 1) with `"Release signing is required (-PrequireReleaseSigning=true), but no valid keystore was configured..."`.
- **New & updated automated suites (`testDebugUnitTest` + `androidTest`):**
  - `HudCustomizationAndQuickToolsTest` (`7` unit tests): default Top Pill inclusion of Undo/Redo/Select, Quick Tools recent/frequent decay & `4..8` window, pinned favorite persistence/reordering, 4-surface HUD/Modal/Hidden customization + anti-lockout guards, Reset Tab/All, `MainActivity` state survival across compact/phone/RTL layouts, modal footer scroll layout, Lagoon hub accessibility node bounds, modal drawer visibility, Brush Puck item reordering, and fullscreen config reconciliation.
  - `ZoomPipelineHardeningTest` (`10` unit tests): async prioritized `RetainedTileCache` rasterization, stale/adjacent-bucket & prior-digest fallback compositing, idle warmup counters, `trimMemory` cache eviction, iterative `ZoomLevel.depth` / `DocumentValidation.numbers` / `DocumentCodec.Parser` traversal, deep `Camera.snapToLevel` overflow-safe `cameraReadout`, `DocumentLimits` soft/hard ceiling notices, epoch-serialized tile publication, latched cancellation, shutdown/reattach worker lifecycle, focus-preserving depth clamps, selection underflow guards, and visible-grid byte-budget checks.
  - `GlassPanelTest` (`5` tests) & `MultiWindowPhoneMatrixTest` (`10` tests): updated for the 13-child `OverlayLayer` hierarchy (`6` non-shell HUD widgets + `6` draggable `FloatingPanel` shells + `ToolbarDock`).
  - `AccessibilityAndLocalizationTest` (`7` tests): **100% string parity** across all 4 locales (`524` strings and `2` string-arrays in `values`, `values-es`, `values-fr`, `values-ar` RTL), plus localized offline User Guides (`docs/USER_GUIDE.md`, `docs/USER_GUIDE_es.md`, `docs/USER_GUIDE_fr.md`, `docs/USER_GUIDE_ar.md`).
  - `androidTest` (`13` tests total): expanded `DeviceSmokeTest` (`11` tests, adding `customizableHudQuickToolsAndAsyncZoomSmokeTest`) and `DrawingFrameProfileTest` (`2` tests, logging `fallbackHits` and `warmupRenders` in `ZoomArtFrames`).
- **HUD & Quick Tools upgrades:**
  - Restored **Undo**, **Redo**, and **Select** to the default **Top Pill** alongside **Quick Tools**, **Layers**, contextual **Delete**, and **More** inside a non-clipping responsive horizontal scroll strip across tablets, Galaxy Note 8 compact width, split-screen, and RTL.
  - Added anchored **`QuickToolsPopoverView`** (dynamic configurable `4..8` Recent/Frequent shelf with 24h decay, drag & TalkBack-accessible Pinned Favorites shelf, secondary Brush Studio + Customize HUD buttons) and **`HudCustomizeModal` / `HudPreferencesStore`** supporting `HUD` / `Modal` / `Hidden` placement, reordering, anti-lockout rules, and per-tab/global reset across **Top Pill**, **Left Palette**, **Lagoon**, and **Brush Puck**.
- **Async zoom-bucket tiling, deep-zoom limits & S Pen polish:**
  - `RetainedTileCache` now runs prioritized off-thread rasterization (`ZoomArt-TileWorker`) with epoch & scale-bucket cancellation, immediate stale/adjacent-bucket/prior-digest fallback compositing during active zoom, idle adjacent-bucket warmup, tuned scene thresholds (`tileCacheStrokeThreshold = 250`, `tileCacheStudioStrokeThreshold = 120`), and `trimMemory` handling on `onTrimMemory` / `onLowMemory` (`14 MiB` tight-heap / `24 MiB` high-RAM cap).
  - Converted deep-zoom hierarchy/codec traversals (`ZoomLevel.depth`, `DocumentValidation.numbers`, `DocumentCodec.Parser`) to iterative traversal, hardened `Camera.snapToLevel` + `cameraReadout` for `200+` nested levels (using the fast `transformTo` path within `<= 30` parent/child hops and the `BigDecimal` relative-ancestor fallback beyond 30 hops), and surfaced `DocumentLimits` (`85%` soft warning + hard limit notices).
  - Added S Pen hover cursor reticle (`onHoverEvent` / `drawHoverReticle`), `StrokeTransforms` tilt/azimuth/velocity preservation, and `ACTION_POINTER_DOWN` cleanup.
- **Dual-device physical USB verification:** completed by the maintainer on both **Samsung Galaxy Tab S9 FE** (`R52X200E6LK`) and **Samsung Galaxy Note 8** (`ce081718958624350c7e`) after the tile-cache fix (`OK (13 tests)` each; results in the post-fix table below). It was repeated on `f3528e7` (batched fallback / queue-promotion changes) and must be repeated after any further render-path change; the Tab S9 FE `10,000`-stroke p50 follow-up was resolved by the re-run of `f3528e7` (`5.51 ms` p50).

## Previous verification — Release hardening pass (items 2–7 + top pill condensation + CI + tablet smoke/profile)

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

### `RetainedTileCache` bypass regression at `1c8e785` (found on USB devices, fixed in the follow-up commit)

**Observed (reported from physical runs of `1c8e785`; `OK (13 tests)` on both devices, but `tileHits=0, tileMisses=0, fallbackHits=0, warmupRenders=0` on all 4 workloads):**

| Device / workload | `1c8e785` (tiling silently bypassed) | `main` baseline above |
|---|---|---|
| Tab S9 FE · `10,000` strokes | `87.32 / 113.89 ms` p50 / p95 | `6.46–8.88 / 12.48–18.38 ms` |
| Tab S9 FE · `mixed_1000strokes` | `220.23 / 431.87 ms` | `5.59–5.90 / 10.23–10.40 ms` |
| Tab S9 FE · `mixed_5000strokes` | 1 frame at `8,131.25 ms` | `8.37–8.74 / 1,162–1,168 ms` |
| Galaxy Note 8 · `10,000` strokes / `mixed_5000strokes` | `5,290 ms` / `4,218 ms` p50 | n/a |

**Root cause.** The PR-review hardening added a visible-grid byte guard to `drawTileGridOverlay`: `tileCount * TILE_BYTES > primaryMaxBytes` returned `false` (direct draw). `primaryMaxBytes` was fixed at roughly `6–20 MiB` (`8–24 MiB` heap-derived budget minus up to `4 MiB` fallback), while a full-screen grid of 512 px tiles on a 2560×1600 tablet or a 1440×2960 Note 8 is `24–40` tiles (`24–40 MiB`). Every frame therefore bypassed the cache, reverting to direct-draw cost, and the failure stayed hidden because the profile tests asserted nothing about the cache.

**Fix.**
- `RetainedTileCache.ensureVisibleCapacity(requiredBytes)` grows the primary LRU on demand to hold the whole visible grid plus headroom (`max(25 %, 2 tiles)`), bounded by `hardMaxBytes` (`maxMemory / 4` clamped to `32–64 MiB`; bitmaps are native memory on API 26+, so the Android 9 Note 8 stays safe). The compositor only draws directly when the grid exceeds `MAX_VISIBLE_TILES = 48` or the hard cap, and counts every such frame in `ZoomableCanvasView.tileGridBypassCount`.
- `onTrimMemory` is centralised in `TrimPolicy` and used by `RetainedTileCache`, `BrushTextureCache` and `ZoomableCanvasView` (reached from `MainActivity.onTrimMemory`/`onLowMemory`): `TRIM_MEMORY_UI_HIDDEN` / legacy `RUNNING_LOW` → soft (halve caches, drop fallbacks, release grown capacity); `TRIM_MEMORY_BACKGROUND` / `MODERATE` / `COMPLETE` and legacy `RUNNING_CRITICAL` → hard (cancel pending, evict everything). After any trim, capacity growth is blocked for `8 s` so a memory-pressured device cannot thrash straight back up.
- Exact blend / glaze / clipping / alpha-lock behaviour is unchanged (those guards remain in `drawScene`).

**Regression guards.**
- `DrawingFrameProfileTest` (both profiles, every workload) now **fails** unless `tileHits + tileMisses > 0`, `engagedFrames > 0` and `gridBypass == 0`; the report line also logs `engagedFrames` and `gridBypass`.
- `ZoomPipelineHardeningTest`: a `25`-tile (`2060×2060`) draw must engage and grow the cache, a grid beyond `48` tiles is counted as a bypass, and `tileBudgetGrowsToFitVisibleGridAndTrimLevelsShrinkItOnAndroid9And16` covers growth, the hard cap, `UI_HIDDEN`/`BACKGROUND` and legacy trim levels.

**Post-fix physical-device verification (user-supplied USB run of the fix, 11 December 2026 ~18:45 local; `OK (13 tests)` on both devices, `missedMetrics=0` except where noted):**

| Workload | Tab S9 FE `SM-X510` (`R52X200E6LK`) p50 / p95 | Tile counters (hits / misses / fallback / warmup) | Galaxy Note 8 `SM-N950U` (`ce081718958624350c7e`) p50 / p95 | Tile counters (hits / misses / fallback / warmup) |
|---|---|---|---|---|
| `1,000` strokes | `5.90 / 10.12 ms` (`2` > 16.7) | `9,484 / 68 / 135 / 9` | `8.15 / 16.85 ms` (`19` > 16.7) | `7,095 / 82 / 229 / 11` |
| `10,000` strokes | `13.42 / 15.31 ms` (`9` > 16.7) | `8,315 / 62 / 779 / 5` | `7.28 / 19.99 ms` (`47` > 16.7) | `5,833 / 72 / 922 / 6` |
| `mixed_1000strokes` | `5.72 / 11.41 ms` | `9,358 / 69 / 512 / 10` | `5.02 / 11.56 ms` (`4` missed metrics) | `6,655 / 79 / 705 / 8` |
| `mixed_5000strokes` | `6.17 / 9.86 ms` | `6,136 / 58 / 3,370 / 5` | `3.92 / 5.92 ms` | `3,444 / 43 / 2,525 / 0` |

`engagedFrames` ≈ total frames and `gridBypass=0` on all `8` runs, so `RetainedTileCache` engaged on every workload on both devices. The old `~1.16 s` `mixed_5000strokes` p95 on the Tab S9 FE is now `9.86 ms`, and the Note 8 went from multi-second frames (`5,290 ms` / `4,218 ms` p50) to `7.28 ms` / `3.92 ms` p50 with no crashes or OOMs reported.

**Re-verification after the batched fallback lookup (user-supplied USB run of commit `f3528e7`, 12 December 2026 ~04:07 local; `OK (13 tests)` on both devices):**

| Workload | Tab S9 FE p50 / p95 | Tile counters (hits / misses / fallback / warmup) | UI composite / fallback lookup (ms per frame) | Galaxy Note 8 p50 / p95 | Tile counters | UI composite / fallback lookup (ms per frame) |
|---|---|---|---|---|---|---|
| `1,000` strokes | `6.92 / 10.08 ms` (`2` > 16.7) | `9,499 / 68 / 148 / 9` | `0.497 / 0.040` | `7.00 / 14.88 ms` (`9` > 16.7) | `7,203 / 82 / 187 / 11` | `0.755 / 0.030` |
| `10,000` strokes | `5.51 / 9.29 ms` (`1` > 16.7) | `8,263 / 62 / 834 / 5` | `0.455 / 0.088` | `6.98 / 14.63 ms` (`5` > 16.7) | `5,802 / 72 / 961 / 6` | `0.554 / 0.042` |
| `mixed_1000strokes` | `6.58 / 9.30 ms` | `9,328 / 69 / 536 / 10` | `0.364 / 0.028` | `7.92 / 13.96 ms` (`1` missed metric) | `6,670 / 79 / 708 / 8` | `0.635 / 0.035` |
| `mixed_5000strokes` | `8.23 / 11.75 ms` | `6,173 / 61 / 3,340 / 5` | `0.397 / 0.098` | `3.89 / 5.04 ms` | `3,458 / 43 / 2,507 / 0` | `0.337 / 0.074` |

`engagedFrames` ≈ total frames and `gridBypass=0` on all `8` runs. The Tab S9 FE `10,000`-stroke p50 improved from `13.42 ms` to `5.51 ms` (p95 `15.31` → `9.29 ms`), now at or below the `main` baseline of `6.46–8.88 ms` p50 / `12.48–18.38 ms` p95, so the earlier open follow-up is **resolved on the user-supplied measurement**. UI-thread tile compositing costs `0.34–0.76 ms` per frame and fallback lookup `0.03–0.10 ms` per frame on both devices, so fallback compositing is no longer a significant UI-thread cost. The Note 8 `10,000`-stroke p50 improved from `7.28 ms` to `6.98 ms` and its p95 from `19.99 ms` to `14.63 ms` (`47` → `5` frames > 16.7 ms). Caveats: single runs per device (run-to-run variance of a few ms is normal, e.g. Tab S9 FE `mixed_5000strokes` p50 moved `6.17` → `8.23 ms`, still within the `main` range of `8.37–8.74 ms`), the Note 8 ran `360` frames per workload versus `540` on the Tab S9 FE (refresh-rate difference), and the Note 8 `mixed_1000strokes` run reported `1` missed metric. Re-run after any further render-path change.

## Remaining release work (external / manual)

All local automated checks in the cloud VM — `326` local unit & Robolectric tests across `42` suites, `lintDebug` (0 errors), `lintRelease` (0 errors), signed-guard/`-PrequireReleaseSigning=true` check, release APK & `.aab` builds — are green. What remains before merging PR branch `feat/hud-customization-and-async-zoom-tiling` to `main` and publishing a store release is physical USB hardware verification and release-key provisioning:

1. **(Done for commit `05f4a3c`, see the post-fix table above; repeat after any further render-path change; the Tab S9 FE `10,000`-stroke p50 follow-up is resolved, see the re-verification table.)** **Physical dual-device USB `connectedDebugAndroidTest` & per-device `DrawingFrameProfileTest` comparison (Samsung Galaxy Tab S9 FE + Samsung Galaxy Note 8):** Attach both USB devices, confirm serials via `adb devices -l`, and execute the full `13`-test instrumentation suite (`DeviceSmokeTest` [11] + `DrawingFrameProfileTest` [2]) individually on each device. **Before installing the new build, save each device's prior-build reports** (`adb -s DEVICE_SERIAL shell "run-as com.example.zoomart sh -c 'cat cache/frame_profile_*.txt cache/mixed_frame_profile_*.txt'" > baseline_DEVICE_SERIAL.txt`), because a new run overwrites the same filenames, and compare only metrics present in both builds (older reports lack `fallbackHits`, `warmupRenders`, `engagedFrames`, `gridBypass`). Then retrieve the per-device `DrawingFrameProfileTest` reports (`frame_profile_*.txt` / `mixed_frame_profile_*.txt` in `run-as com.example.zoomart cat cache/...` and `ZoomArtFrames` logcat) and compare each device's before-and-after p50, p95, and cache-counter deltas (`tileHits`, `tileMisses`, `fallbackHits`, `warmupRenders`) against a baseline captured on that same device to confirm zero crashes/ANRs and improved zoom-transition frame stability.
2. **Manual S Pen, phone & layout-clamping ergonomic pass:** Manually spot-check Top Pill Undo/Redo/Select + Quick Tools & Pinned Favorites popover, 4-surface HUD customization modal, S Pen hover reticle, Lagoon flick ergonomics, Brush Puck scrubbing, and compact width, split-screen, and RTL resize transitions—verifying Brush Puck bounds remain clamped within the viewport after resizing (not only modal widths).
3. **Upload signing provisioning & Play internal track:** The signing pipeline is wired end to end (`app/build.gradle.kts` reads `keystore.properties` or `ZOOMART_UPLOAD_*`; `.github/workflows/android.yml` decodes `ZOOMART_UPLOAD_KEYSTORE_BASE64` and switches to `-PrequireReleaseSigning=true` when it is present) and was verified in the cloud VM with a throwaway key (`apksigner verify` passed; the key was discarded). **No production upload key exists yet and no Actions secrets are set**, so CI currently builds unsigned release artifacts. To provision it, run `scripts/provision-upload-key.sh --github Strongfabandrepair/ZoomArt-Android` on a trusted machine (generates a 4096-bit PKCS12 upload key, writes the git-ignored `keystore.properties`, stores the four `ZOOMART_UPLOAD_*` Actions secrets, prints the SHA-256 for Play Console), back the keystore up offline, then run `scripts/verify-signed-release.sh` and complete Play internal-track signed upgrade testing.

## Repeat local verification

Use JDK 17 and Android SDK 36:

```powershell
.\gradlew.bat testDebugUnitTest lintDebug lintRelease assembleDebug assembleDebugAndroidTest assembleRelease bundleRelease --console=plain
adb devices -l
# Repeat for EACH connected device serial (Samsung Galaxy Tab S9 FE and Samsung Galaxy Note 8):
adb -s DEVICE_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s DEVICE_SERIAL install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s DEVICE_SERIAL shell am instrument -w com.example.zoomart.test/androidx.test.runner.AndroidJUnitRunner
adb -s DEVICE_SERIAL shell "run-as com.example.zoomart sh -c 'cat cache/frame_profile_*.txt cache/mixed_frame_profile_*.txt'"
```

References: [Android 16 setup](https://developer.android.com/about/versions/16/setup-sdk), [AGP/API compatibility](https://developer.android.com/build/releases/about-agp), [Android 16 behavior changes](https://developer.android.com/about/versions/16/behavior-changes-16).

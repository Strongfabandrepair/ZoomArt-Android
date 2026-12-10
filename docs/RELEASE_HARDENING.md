# Release hardening — updated December 2026

## Latest verification — Sketchbook hybrid UI & Custom Brush Studio snapshot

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

## Historical drawing frame profile (baseline)

Deterministic 40-point stroke grids rendered through a hardware-backed canvas while panning and zooming for six seconds on Galaxy Tab S9 FE (Android 16). Measurements include cold rendering and are diagnostic baselines, not a benchmark gate.

| Workload | Initial median / p95 | After cache and culling changes |
|---|---|---|
| 1,000 strokes / 40,000 points | 12.73 / 17.77 ms | 11.97 / 15.16 ms |
| 10,000 strokes / 400,000 points | 3,170 / 3,299 ms | 114.24 / 130.55 ms |

A final repeat measured 12.44 / 16.96 ms for 1,000 strokes and 149.55 / 167.94 ms for 10,000 strokes.

The original 8 MiB outline cache thrashed when the working set exceeded it. Cache capacity now follows a bounded fraction of the app heap (8–32 MiB); spatial queries also reject offscreen neighbours within the same grid bucket. Dense drawings (10,000+ visible strokes, especially with textured studio stamps) still require retained rendering or tiling before release quality.

## Remaining release work

1. **Hardware re-verification of Hybrid HUD & Brush Studio:** Run the instrumentation suite and manual S Pen pass on Galaxy Tab S9 FE and a physical phone to verify Lagoon flick ergonomics, Brush Puck scrubbing, Custom Brush Studio scrolling, and dual-texture frame pacing.
2. **Process-death durability:** Background snapshot capture still copies geometry on the UI thread; process termination before an atomic commit can lose the latest queued revision. Add fault-injection tests and an incremental journal or immutable document model before claiming crash-proof saving.
3. **Resumable archive jobs:** Archive import/export runs as Activity work rather than resumable background jobs; add progress/retry UI and orphaned-asset cleanup.
4. **Dense drawing performance:** Profile mixed dual-texture/glaze brush scenes and evaluate retained tile caching for 10,000+ stroke documents.
5. **Localization & accessibility:** Extract remaining hardcoded strings (including new Hybrid HUD / Brush Studio labels) to resources, add translations, and audit TalkBack, Switch Access, large font, and contrast.
6. **Multi-window & phone matrix:** Verify actual split-screen, portrait/landscape transitions with open Brush Studio/Lagoon/Puck, keyboard/SAF interruptions, and physical phones.
7. **Release pipeline & signing:** Verify remote CI runs, configure production upload-key signing, and complete Play internal-track upgrade testing.

## Repeat local verification

Use JDK 17 and Android SDK 36:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug assembleDebugAndroidTest assembleRelease bundleRelease lintDebug lintRelease --console=plain
adb -s DEVICE_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s DEVICE_SERIAL install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s DEVICE_SERIAL shell am instrument -w com.example.zoomart.test/androidx.test.runner.AndroidJUnitRunner
```

References: [Android 16 setup](https://developer.android.com/about/versions/16/setup-sdk), [AGP/API compatibility](https://developer.android.com/build/releases/about-agp), [Android 16 behavior changes](https://developer.android.com/about/versions/16/behavior-changes-16).

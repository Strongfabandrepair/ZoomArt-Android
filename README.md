<p align="center">
  <img src="docs/brand/zoomart-banner.jpg" alt="ZoomArt — A little mark. An endless world." width="100%" />
</p>

<p align="center">
  <a href="https://github.com/Strongfabandrepair/ZoomArt-Android/actions/workflows/android.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/Strongfabandrepair/ZoomArt-Android/android.yml?branch=main&label=CI&style=flat-square&color=1CA7B8" alt="CI Status" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026%E2%80%9336)-D9A441?style=flat-square&logo=android&logoColor=0D0C0B" alt="Android API 26-36" />
  <img src="https://img.shields.io/badge/Kotlin-JDK%2017-16424A?style=flat-square&logo=kotlin&logoColor=F3E7D2" alt="Kotlin / JDK 17" />
  <img src="https://img.shields.io/badge/Version-0.7.0%20(dev)-C8652B?style=flat-square&logo=android&logoColor=F3E7D2" alt="Version 0.7.0" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-F3E7D2?style=flat-square" alt="MIT License" />
  </a>
</p>

# ZoomArt

**A little mark. An endless world.**

ZoomArt is an Android infinite-zoom drawing studio combining a **Sketchbook Tablet + Sketchbook Pro hybrid workspace** with a **Custom Brush Studio** and nested local zoom-coordinate rendering. Its **Atelier Gold & Peacock Teal** visual identity pairs a matte-obsidian impasto welcome backdrop and frosted smoked-glass cards with deep teal-slate enamel containers, burnished brass framing, luminous copper-amber active states, tactile spring micro-interactions, and a 28-icon unified vector suite across the welcome screen, corner **Lagoon** marking menu, medallion **Brush Puck**, vertical **Brush Palette**, floating **Layer Stack**, and **Your Studio** project library.

> **Development Status:** Currently **0.7.0** (pre-release) for **Android 8.0+ (API 26)**, targeting **API 36**. Deep zoom has resource and precision limits; imported images remain raster images.

---

## Start Here

- **[User Guide](docs/USER_GUIDE.md)** — drawing, Lagoon & Brush Puck gestures, Custom Brush Studio, guides, symmetry, layers, projects, and exports (also bundled offline in the app).
- **[Hybrid Studio Architecture](docs/HYBRID_STUDIO.md)** — spatial HUD layout, Lagoon marking menu, Brush/Color Puck, Custom Brush Engine, and overlay tokens.
- **[Documentation Index](docs/README.md)** — current references and historical engineering records.
- **[Brand & Icon System](docs/BRAND_GUIDE.md)** — Atelier Gold & Peacock Teal palette, semantic overlay tokens, Nano Banana 3 hero artwork, adaptive launcher, and 28-icon catalog.
- **[Release Hardening](docs/RELEASE_HARDENING.md)** — measured performance, verification, and remaining release work.
- **[Changelog](CHANGELOG.md)** — development snapshot history.

---

## What Is Implemented

- **Sketchbook Tablet + Sketchbook Pro Hybrid HUD (4-Surface Customizable):**
  - **Bottom-Left Corner Lagoon:** Quarter-circle 6-wedge radial marking menu (*File/Canvas*, *Edit/Transform*, *Brush & Color*, *Tools/Guides*, *View/Navigation*, *UI Visibility Toggle*) supporting customizable wedge toggles, tap submenus, press-drag-release flick gestures, outside-arc canvas passthrough, and a left-handed bottom-right mirror option in Settings.
  - **Floating Dual-Ring Brush Puck & Color Puck:** Draggable overlay with horizontal brush-size scrubbing (with live center-viewport concentric preview), vertical opacity/flow scrubbing, customizable center action (default Brush ↔ Eraser toggle), and a Color Puck mode for Hue ring + Saturation/Luminance scrubbing.
  - **Top Floating Pill / Vertical Dock & Quick Tools / Favorites Popover (`QuickToolsPopoverView`):** Adaptive responsive strip restoring **Undo**, **Redo**, and **Select** to the default pill alongside **Quick Tools**, **Layers**, contextual **Delete** (in Selection mode), and **More** without compact/split-screen clipping; vertical dock mode wraps the **Hide/Show tools** toggle cleanly and scales tightly to the active button count with no trailing empty space. Tapping **Quick Tools** opens a floating popover with a dynamic `4..8` **Recent / Frequent** shelf (usage + 24h decay), drag/Up-Down reorderable **Pinned Favorites**, and secondary access to Brush Studio and HUD customization.
  - **Customizable HUD (`HudCustomizeModal` & `HudPreferencesStore`):** Configure visibility (`HUD`, **Modal / Overflow**, or **Hidden** with anti-lockout guards), drag + TalkBack move-up/down order, Left Palette visibility, and **Reset Tab / Reset All** across **Top Pill**, **Left Palette**, **Lagoon**, and **Brush Puck**; persists across process death, multi-window resize, and activity recreation.
  - **Left Floating Brush Palette & Tool Drawer:** Draggable via its top grip handle anywhere inside the window (with persisted coordinates, viewport clamping, and automatic leftward drawer flip when placed on the right half), customizable quick-access vertical category slots, scrollable expandable categorized Brush Library Drawer adapting cleanly to split-screen viewports, Studio edit launcher, and a pinned live Color Swatch + Colorless Blender toggle.
  - **Right Floating Layer Stack:** Live miniature layer thumbnails, visibility, lock, undoable **Alpha Lock** and **Clipping Mask**, header active-layer opacity track, per-layer opacity sliders, drag/button reorder, and **11 Blend Modes** (`Normal`, `Multiply`, `Screen`, `Overlay`, `Darken`, `Lighten`, `Color Dodge`, `Color Burn`, `Soft Light`, `Hard Light`, `Add/Glow`).
- **Custom Brush Engine & Brush Studio:**
  - Parametric, JSON-serializable `BrushPreset` schema with **25 built-in Sketchbook-inspired presets** across *Primary / Pencils*, *Markers* (including **Copic Blending Marker** with true alpha-accumulation glaze mode), *Airbrushes & Paint*, and *Smudge, Blur & Erasers*.
  - Dual-texture stamp + procedural seamless grain pipeline (`Canvas`, `Cold Press Watercolor`, `Rough Tooth`, `Marker Bleed`, `Halftone`) using stroke-level world-space `DST_IN` masking, band-free Copic glaze compositing, rounded chisel nibs, scale-aware continuous vector ribbons for zero-scatter round brushes, and bounded LRU caching for tinted grain shaders (`48`) and soft-dab radial gradients (`128`).
  - Interactive cubic Bezier **Stylus Dynamics** curves mapping `MotionEvent` Pressure, Tilt/Azimuth, and Velocity to Size, Opacity, Flow, and Scatter (plus `StrokeTransforms` tilt/azimuth/velocity preservation and an S Pen hover reticle).
  - Start/end taper, tip sharpness, wet mix/paint load/dilution, per-dab HSB jitter, live interactive **Scratchpad**, and JSON preset import/export.
- **Precision Drawing Aids:**
  - **Interactive Guides:** Straight Ruler, Ellipse Guide, French Curve (3 profiles), and Perspective Grid with draggable handles and stroke projection.
  - **Dynamic Symmetry:** Vertical, Horizontal, 4-Way, and **Radial Symmetry (2–16 axes)** with single-step atomic Undo/Redo.
  - **Predictive Stroke (Levels 1–5):** Non-destructive live curve smoothing plus pen-up recognition for straight lines, circles, ellipses, circular arcs, triangles, rectangles/squares, polygons, and 5-point stars (with Level 5 preserving corners and star spikes), plus explicit **Done** / **Cancel** actions on `ShapesPanel` and a persistent global **Active Mode** HUD badge.
- **Infinite-Zoom Canvas, Async Tiling, Deep-Zoom Safeguards & Durable Storage:**
  - Nested local zoom-coordinate frames (`LevelTree` / `Camera`), allocation-free `StrokeIndex.queryVisibleLevelSet` spatial culling, prioritized off-thread `512×512` `RetainedTileCache` (`ZoomArt-TileWorker` with epoch/bucket cancellation, immediate stale/adjacent-bucket/prior-digest fallback compositing, idle adjacent-bucket warmup, tuned `250`/`120` thresholds, and `trimMemory` eviction), iterative deep-zoom traversal (`ZoomLevel.depth`, `DocumentValidation.numbers`, `DocumentCodec.Parser`), `200+`-level overflow-safe `Camera` math + scientific readout, and shared `DocumentLimits` soft/hard user notices.
  - Copy-on-write checkpoints (`SessionWriter`) paired with CRC32 write-ahead journaling (`SessionJournal`) for crash recovery, linked project autosave (once manually saved or opened from the library, 15s autosaves continue updating that saved project location alongside `zoomart_session.json`), resumable background `.zoomart` archive import/export jobs (`ArchiveJobManager` / `ArchiveJobService`) with progress/retry/cancel controls, conservative orphan-asset cleanup, searchable project gallery with cached thumbnails, PNG framing previews, and MP4 bookmark tours.
- **Localization, Accessibility, Multi-Window & Atelier Motion:**
  - Complete **English, Spanish (`es`), French (`fr`), and Arabic (`ar`, RTL)** translations (**545 strings + 2 string-arrays** per locale), `ExploreByTouchHelper` / `AccessibilityDelegateCompat` delegates across custom Canvas widgets (`LagoonMenuView`, `BrushPuckView`, `DynamicsCurveView`, `ActiveOpacityTrackView`, `QuickToolsPopoverView`, `HudCustomizeModal`), 48dp minimum touch targets (including shared `FloatingPanel` header **✕** close buttons and modal **Cancel** actions), compact-phone `>= 9sp` uniform toolbar label autosizing, `fontScale = 2.0f` safety, and WCAG AA >= 4.5:1 text contrast.
  - Multi-window/split-screen & rotation resize clamping (`FloatingPanel.reclampToParent`, `OverlayLayer.reclampHudWidgets`) plus full `MainActivity` `onSaveInstanceState` / restoration across tool, brush, panel, puck, drawer, HUD config, Quick Tools, and modal state.
  - Unified **Atelier Gold & Peacock Teal** identity (`#0D0C0B` / `#0E2D33` / `#16424A` / `#1CA7B8` / **`#4EDCE6` unified icon cyan (`atelier_icon_cyan`)** / `#D9A441` / `#F3CF7A` / `#C8652B` / `#F09446` / `#F3E7D2`), `28` unified `24dp` rounded-stroke vector icons (`1.7`-unit stroke), position-invariant Puck silhouette shadow (`outlineProvider = null`, `translationZ = 10dp`) with 3 restored cyan corner socket controls, dynamic preset/tool global mode pill, spatial 3D depth relief & 315° bevel lighting (`Z=0/6/10/14/20dp`), cross-API `AtelierBlur` StackBlur frosted smoked-glass welcome card + API 33+ cached AGSL `RuntimeShader` metallic/Fresnel pass (`AtelierShaders`, falling back to multi-stop Canvas bevels on API 28–32), tactile `Springs` physics (including physical `translationZ` press/lift + transient hardware layers + Reduce Motion instant-snap fallback), power/stroke-time ambient suspension, and offline Title-screen User Guides packaged in all 4 locales (`USER_GUIDE.md`, `USER_GUIDE_es.md`, `USER_GUIDE_fr.md`, `USER_GUIDE_ar.md`).

---

## Brand & Visual Identity

<p align="center">
  <img src="docs/brand/zoomart-mark.svg" alt="ZoomArt Atelier Mark" width="96" />
</p>

ZoomArt's infinity-pencil mark pairs a metallic brushed-gold (`#D9A441` / `#F3CF7A`) and peacock-teal (`#1CA7B8` / `#4EDCE6`) infinity ribbon with a diagonally piercing gold pencil over obsidian stardust (`#0D0C0B`). All HUD containers, medallions, dials, and Studio panels render responsive deep-teal enamel and burnished brass chrome via `AtelierChromeDrawable`, `GlassStyle`, and `StudioOverlayTokens`.

<details>
<summary>View Toolbar Icon Catalog</summary>
<p align="center">
  <img src="docs/brand/icon-catalog.svg" alt="ZoomArt Toolbar Icon Catalog" width="100%" />
</p>
</details>

See [docs/BRAND_GUIDE.md](docs/BRAND_GUIDE.md) and [docs/STUDIO_THEME.md](docs/STUDIO_THEME.md) for full palette tokens, responsive chrome rules, spring motion architecture, launcher layers, and Reduce Motion behavior.

---

## Build & Verify

Use **JDK 17**, **Android SDK 36**, and the checked-in Gradle wrapper (Gradle **9.7.1** / Android Gradle Plugin **8.9.2**). Configure the SDK using `local.properties` or standard Android SDK environment variables (`ANDROID_HOME` / `ANDROID_SDK_ROOT`). Never commit machine-specific paths or signing keys.

For optional signed release builds, copy [`keystore.properties.example`](keystore.properties.example) to `keystore.properties` (git-ignored) or set `ZOOMART_UPLOAD_STORE_FILE`, `ZOOMART_UPLOAD_STORE_PASSWORD`, `ZOOMART_UPLOAD_KEY_ALIAS`, and `ZOOMART_UPLOAD_KEY_PASSWORD`. Pass `-PrequireReleaseSigning=true` to fail fast if upload signing credentials are missing; without credentials, release tasks produce unsigned artifacts cleanly. [`scripts/provision-upload-key.sh`](scripts/provision-upload-key.sh) generates the upload key, writes `keystore.properties`, and (with `--github OWNER/REPO`) stores the CI secrets; [`scripts/verify-signed-release.sh`](scripts/verify-signed-release.sh) builds and `apksigner`-verifies a signed release.

```powershell
.\gradlew.bat testDebugUnitTest lintDebug lintRelease assembleDebug assembleDebugAndroidTest assembleRelease bundleRelease --console=plain
```

On macOS/Linux, run `./gradlew` with the same tasks.

| Artifact | Location |
| --- | --- |
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` |
| Unsigned optimized APK | `app/build/outputs/apk/release/app-release-unsigned.apk` |
| Release bundle | `app/build/outputs/bundle/release/app-release.aab` |
| Test / lint reports | `app/build/reports/` |

Install debug and test APKs on a connected device, then run instrumentation tests:

```bash
adb -s DEVICE_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s DEVICE_SERIAL install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s DEVICE_SERIAL shell am instrument -w com.example.zoomart.test/androidx.test.runner.AndroidJUnitRunner
```

The full device suite includes an isolated drawing frame profile (`DrawingFrameProfileTest`). For functional smoke checks alone, pass `-e class com.example.zoomart.DeviceSmokeTest` before the runner component. Back up artwork before testing experimental builds.

---

## Verification & Known Limits

On `main`, **`363` local unit & Robolectric tests across `43` suites**, `lintDebug` (0 errors), `lintRelease` (0 errors), `assembleDebug`, `assembleDebugAndroidTest`, and signed `assembleRelease` (`-PrequireReleaseSigning=true`) pass with zero failures and zero lint errors, alongside dual-device USB `DrawingFrameProfileTest` (`OK (2 tests)` on both API 36 AGSL and API 28 Canvas/StackBlur tiers, `gridBypass=0`), `DeviceSmokeTest` (`11` tests), 2,500-event Monkey passes (`seed 20261214`, `0` crashes/ANRs), visual parity checks, and clean in-place signed release upgrades with 100% SHA-256 artwork retention on **Samsung Galaxy Tab S9 FE** and **Samsung Galaxy Note 8**. Automated unit/Robolectric coverage includes:

- `QaChecklistRegressionTest` (`6` tests: band-free Copic glaze layering, Wet Oil soft edges + seamless canvas grain + tile-cache parity, zero-circle HB Pencil strokes zoomed 50× at 0 scatter, responsive wrapped vertical dock sizing, draggable/clamped Left Brush Palette repositioning + leftward drawer flip, and 15s autosave updates to linked saved projects without overwriting after **Start New**).

- `HudCustomizationAndQuickToolsTest` (`7` tests: restored Top Pill Undo/Redo/Select defaults, Quick Tools `4..8` Recent/Frequent 24h decay, pinned favorite persistence & reorder, 4-surface HUD/Modal/Hidden placement + anti-lockout guards, Reset Tab/All, compact/RTL persistence, modal footer scroll sizing, Lagoon hub virtual node bounds, modal drawer visibility, Brush Puck item reordering, and fullscreen config reconciliation).
- `ZoomPipelineHardeningTest` (`6` tests: async prioritized `RetainedTileCache`, stale/adjacent-bucket/prior-digest fallback compositing, idle warmup counters, `trimMemory` eviction, iterative `ZoomLevel.depth`/`DocumentValidation`/`DocumentCodec`, `200+`-level `Camera` safety, `DocumentLimits` soft/hard notices, epoch-serialized tile publication, latched cancellation, shutdown/reattach worker lifecycle, focus-preserving depth clamps, selection underflow guards, and visible-grid byte-budget checks).
- `HybridStudioTest` & `GlassPanelTest` (25 built-in presets, `BrushPreset` JSON round-trips, `DynamicsCurve`, `PredictiveStrokeEngine`, all 4 drawing guides, 16-axis radial symmetry, 11 blend modes + alpha-lock/clipping-mask persistence, 14-child `OverlayLayer` with canvas-only stylus hover reticle suppression + Active Mode badge + Lagoon/Brush Puck/fullscreen HUD toggles).
- `DurabilityFaultInjectionTest` (CoW snapshots, CRC32 write-ahead `SessionJournal` crash recovery, corrupted journal tail resilience).
- `ArchiveJobTest` (persistent `.zoomart` queue, cancel/retry/resume, conservative orphan-asset cleanup).
- `DenseRenderingPerformanceTest` (`BrushTextureCache` shader/gradient LRUs, allocation-free `StrokeIndex.queryVisibleLevelSet`, pixel-exact `512×512` `RetainedTileCache` parity across mixed glaze/grain/`MULTIPLY`/alpha-lock layers).
- `AccessibilityAndLocalizationTest` (Spanish, French, Arabic RTL across activities, `ExploreByTouchHelper` / `AccessibilityDelegateCompat` nodes & actions, `545` strings + `2` arrays parity, 48dp targets, `fontScale = 2.0f`, WCAG AA >= 4.5:1 text contrast).
- `MultiWindowPhoneMatrixTest` (phone portrait/landscape, compact split `320×480`/`320×320`, tablet split, RTL layout, `onSaveInstanceState` recreation, `onMultiWindowModeChanged` reclamping, IME insets, SAF pause flush).

Physical USB dual-device instrumentation (`DeviceSmokeTest` [11] + `DrawingFrameProfileTest` [2]) and the Tab S9 FE S Pen QA checklist run on **Samsung Galaxy Tab S9 FE** (`R52X200E6LK`, Android 16) and **Samsung Galaxy Note 8** (`ce081718958624350c7e`, Android 9), with release verification, benchmarks, and remaining manual sign-off tracked in [docs/RELEASE_HARDENING.md](docs/RELEASE_HARDENING.md) and [docs/qa/s_pen_dual_device_checklist.md](docs/qa/s_pen_dual_device_checklist.md).

---

## Architecture

ZoomArt uses programmatic Kotlin Android Views with strict canvas/overlay separation and pure-JVM model code:

- **Infinite-Zoom Core & Limits:** `Camera` (including `snapToLevel` using `transformTo` up to `30` hops and `BigDecimal` relative-ancestor fallback beyond that, plus `cameraReadout`), `ZoomLevel` (iterative `depth`), `LevelTree`, `StrokeIndex` (allocation-free `queryVisibleLevelSet`), and `DocumentLimits` (shared `4,096` levels / `512` depth / `200,000` objects / `1,000,000` points limits with `85%` soft warnings).
- **Brush & Assist Engine:** `BrushSpec`, `BrushPreset` / `BrushPresetCodec`, `BrushTextureCache` (bounded grain-shader & soft-dab LRUs), `PredictiveStrokeEngine`, `StrokeTransforms`, and `DrawingGuideState` power dual-texture stamping, stylus dynamics (pressure, tilt/azimuth, velocity, hover reticle), predictive geometry, and screen-space guides while storing finalized strokes in level-local world coordinates.
- **Scene & Async Tile Pipeline:** `DrawingViewModel`, `LayerData` (11 blend modes, alpha lock, clipping mask), `RetainedTileCache` (off-thread `ZoomArt-TileWorker`, stale/adjacent-bucket/prior-digest fallback, idle warmup, `trimMemory`), and `ZoomableCanvasView` (tuned `250` direct / `120` studio thresholds) own rendering, flood fill, selections, and touch/stylus/hover routing.
- **Customizable Hybrid HUD & Multi-Window Layer:** `OverlayLayer` (14 children, gesture-isolated sibling above the canvas with `reclampHudWidgets()`, `onSizeChanged()`, and canvas-only stylus hover reticle suppression via `containsHudAt`) hosts the responsive Top Pill `FloatingPanel` dock (restored Undo, Redo, Select, Quick Tools, Layers, contextual Delete, More), 6 draggable tool shells (`BrushPanel`, `LayersPanel`, `PinsPanel`, `ShapesPanel` with Done/Cancel, `BlendPanel`, `ImagePanel`), persistent **Active Mode** badge, and 6 HUD widgets/modals (`LeftBrushPaletteView` with compact `9–10sp` autosized labels, `BrushPuckView`, `LagoonMenuView`, `QuickToolsPopoverView`, `BrushStudioModal`, `HudCustomizeModal`), persisted via `HudPreferencesStore` and `MainActivity` recreation state.
- **Persistence & Export:** Iterative `DocumentCodec` / `DocumentValidation`, CoW `SessionWriter`, CRC32 `SessionJournal`, `ArchiveJobManager` / `ArchiveJobService`, `ProjectLibrary` (with orphan-asset cleanup), and PNG/MP4 exporters handle crash-resilient saves, checkpoints, portable `.zoomart` archives, and previews.

---

## Contributing & Policies

- [Contributing Guide](CONTRIBUTING.md)
- [Security Policy](SECURITY.md)
- [Code of Conduct](CODE_OF_CONDUCT.md)
- [License (MIT)](LICENSE)

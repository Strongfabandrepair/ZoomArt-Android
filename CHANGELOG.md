# Changelog

## Unreleased — orbital studio development snapshot

The application still reports version 0.7.0. This snapshot consolidates the preceding working changes and updates its workspace architecture, brush engine, and documentation; it is not a store release.

### Fix: Canvas-only stylus hover reticle, compact toolbar autosizing, predictive polygons/stars & active-mode HUD — December 2026

- **Canvas-only stylus hover reticle (`OverlayLayer`, `ZoomableCanvasView`, `FloatingPanel`, `LeftBrushPaletteView`, `BrushPuckView`, `LagoonMenuView`, `QuickToolsPopoverView`, `BrushStudioModal`, `HudCustomizeModal`, `MainActivity`):** Added `OverlayLayer.containsHudAt(x, y)` geometry hit-testing (covering Top Pill / dock, Left Brush Palette strip + open drawer, Brush Puck circle, Lagoon quarter-circle arc only, Active Mode badge, all visible `FloatingPanel`s, and open modals/popovers), overrode `onHoverEvent` across HUD containers so hover events no longer fall through, and cleared any active reticle cleanly on `ACTION_HOVER_EXIT` or HUD overlap so the cursor renders exclusively over exposed canvas.
- **Compact left toolbar label autosizing (`HudResponsivePolicy`, `LeftBrushPaletteView`):** Switched left rail slot labels to bounded-width (`MATCH_PARENT`), single-line `AppCompatTextView`s with `TextViewCompat` uniform autosizing (`9–10sp` synchronized across visible rail buttons on compact widths `< 520dp` or smallest width `< 600dp`), eliminating clipped labels on `360dp`/`411dp` portrait and landscape phone layouts while keeping tablet sizing (`9.5sp`, `52dp×48dp` slots) unchanged.
- **Predictive Stroke polygons, 5-point stars & Level 5 preservation (`PredictiveStrokeEngine`):** Added `TRIANGLE`, `RECTANGLE`, `POLYGON`, and `STAR` recognition (both 10-vertex outlines and single-stroke pentagrams) across Levels 2–5 with uniform arc-length resampling, sharp-corner arc vetoes, tightened ellipse/circle residual gates, and multi-candidate arbitration so Level 5 preserves crisp corners and star spikes instead of collapsing everything to circles/ovals while keeping freehand scribbles un-snapped.
- **Shape modal Done/Cancel & global active-mode indicator (`ShapesPanel`, `MainActivity`, `ZoomableCanvasView`, `strings_studio.xml`):** Added explicit **Done** and **Cancel** buttons to `ShapesPanel` (Done applies configuration and dismisses; Cancel reverts uncommitted shape settings/in-progress preview and restores the previous tool cleanly), upgraded toolbar chips with amber highlight fill + accent border, and added a persistent `Active Mode` HUD badge (plus 16 localized strings with full 4-locale parity across `values`, `values-es`, `values-fr`, `values-ar`).
- **Verification:** **`340` local unit & Robolectric tests across `43` suites**, `lintDebug` (0 errors), `lintRelease` (0 errors), clean signed `assembleRelease`, in-place upgrades (`adb install -r` with bit-for-bit artwork retention), and dual-device 4,000-event signed-release Monkey runs (seed `20261213`, 0 crashes / 0 ANRs on both **Samsung Galaxy Tab S9 FE** and **Samsung Galaxy Note 8**) pass; see [docs/RELEASE_HARDENING.md](docs/RELEASE_HARDENING.md).

### Fix: Tab S9 FE S Pen QA 1.6 & Section 7 workspace/autosave follow-ups — December 2026

- **Dual-texture, Copic glaze & zoomed-in pencil rendering (`BrushTextureCache`, `ZoomableCanvasView`, `BrushPreset`):** Moved dual-texture paper grain to a stroke-level world-space `DST_IN` mask so Copic Blending Marker and Wet Oil Brush preserve soft feathered dab edges without banding or hard square corners, smoothed the `CANVAS` weave tile, replaced hardcoded world-space stamp radius/spacing clamps with `passScale`-aware minimums, added a continuous variable-width vector ribbon path (`buildDynamicOutlinePath`) for zero/low-scatter round brushes under deep zoom, and defaulted `HB Pencil` `scatterWorld` to `0f`.
- **Vertical dock polish & repositionable Left Brush Palette (`MainActivity`, `LeftBrushPaletteView`, `OverlayLayer`, `HudResponsivePolicy`):** Wrapped the vertical dock's **Hide/Show tools** toggle to 2 lines, replaced the fixed-height scroll box with a content-hugging `ScrollView` capped by viewport height so the card stops cleanly after the last button, added automatic dock orientation rebuild in `onResume()`, and added a top drag grip to `LeftBrushPaletteView` with persisted `(left_palette_x, left_palette_y)` coordinates, viewport clamping, and automatic leftward drawer flip on the right half.
- **Linked project 15s autosave (`AppSettings`, `SessionWriter`, `ProjectLibrary`, `ProjectLibraryActivity`, `MainActivity`):** Linking `active_project_path` on the first manual save (`Save copy` or Lagoon `File -> Save Session` / flick) or when opening a library drawing keeps 15s autosaves and pause saves updating that saved project location alongside `zoomart_session.json`; **Start New** or deleting/trashing clears the link.
- **Verification:** **`332` local unit & Robolectric tests across `43` suites** (including `QaChecklistRegressionTest` [6]), `lintDebug` (0 errors), `lintRelease` (0 errors), signed `assembleRelease`, and signed `bundleRelease` (`-PrequireReleaseSigning=true` with local `upload-keystore.jks`) pass; see [docs/RELEASE_HARDENING.md](docs/RELEASE_HARDENING.md) and [docs/qa/s_pen_dual_device_checklist.md](docs/qa/s_pen_dual_device_checklist.md).

### Fix: `RetainedTileCache` silently bypassed on tablets/phones — December 2026

- A review-hardening byte guard compared the full visible tile grid (`24–40` tiles) to a fixed ~`6–20 MiB` budget, so every frame drew directly (`tileHits=0, tileMisses=0`). The primary budget now grows on demand to fit the visible grid (hard cap `maxMemory / 4`, `32–64 MiB`, `48` tiles), `onTrimMemory` is unified in `TrimPolicy` (`UI_HIDDEN`/`BACKGROUND` plus legacy `RUNNING_*`), and `DrawingFrameProfileTest` / `ZoomPipelineHardeningTest` now fail on any silent bypass. Post-fix physical-device numbers (both devices, 13 tests OK, cache engaged on every workload) are recorded (see [docs/RELEASE_HARDENING.md](docs/RELEASE_HARDENING.md)).

### Fix: tile-compositor profiling follow-ups, review hardening & signing tooling — December 2026

- **Fallback compositing (`RetainedTileCache.findFallbackPatchesFor`, `ZoomableCanvasView`):** fallback patches for all missing visible tiles are now resolved once per frame (one lock, one cache snapshot, bounds computed once per entry) instead of once per missing tile, the per-frame studio-stroke scan is skipped once the plain stroke threshold is met, and the profile test now logs `uiTileCompositeMsPerFrame` / `fallbackLookupMsPerFrame` so the Tab S9 FE `10,000`-stroke p50 can be attributed on-device. Measured by the maintainer on both USB devices at `f3528e7` (`OK (13 tests)` each): Tab S9 FE `10,000` strokes p50 `13.42` → `5.51 ms` (p95 `9.29 ms`), Note 8 `6.98 / 14.63 ms`, UI tile compositing `0.34–0.76 ms` and fallback lookup `0.03–0.10 ms` per frame; see `docs/RELEASE_HARDENING.md`.
- **Review fixes:** latched-cancelled jobs no longer absorb new requests, queued warmups are re-ordered when promoted to visible priority, task cleanup removes only its own reservation, `cancelPending` no longer clobbers the pending counter, cached warmup tiles count against spare capacity, corner-resize skips unprojectable objects, import validation no longer stacks every array element, the Brush Puck Quick Tools badge has a TalkBack/Switch Access action, and the left palette respects Hide UI when its drawer closes.
- **Signing tooling:** `scripts/provision-upload-key.sh` and `scripts/verify-signed-release.sh`; a signed release was verified in the cloud VM with a throwaway key. No production key or Actions secret is provisioned yet.

### Latest: Customizable HUD, Quick Tools & Favorites, Async Zoom Tiling & Deep-Zoom Safeguards — December 2026

- **Restored Top Pill & Quick Tools / Favorites Popover (`MainActivity`, `QuickToolsPopoverView`):** Restored **Undo**, **Redo**, and **Select** to the default Top Pill alongside **Quick Tools**, **Layers**, contextual **Delete**, and **More** inside a non-clipping responsive horizontal scroll container; replaced direct Brush Studio launch with an anchored `QuickToolsPopoverView` offering a configurable `4..8` **Recent / Frequent** shelf (with 24h decay), drag + TalkBack reorderable **Pinned Favorites**, and secondary access to Brush Studio / Customize HUD.
- **4-Surface Customizable HUD System (`HudCustomization`, `HudPreferencesStore`, `HudCustomizeModal`, `LeftBrushPaletteView`, `LagoonMenuView`, `BrushPuckView`, `SettingsActivity`):** Added customizable placement (`HUD`, **Modal / Overflow**, or **Hidden** with anti-lockout rules), drag + TalkBack reordering, Left Palette visibility toggle, Brush Puck center action customization, and **Reset Tab / Reset All** across Top Pill, Left Palette, Lagoon, and Brush Puck with full lifecycle persistence.
- **Async Zoom-Bucket Tiling & Memory Hygiene (`RetainedTileCache`, `BrushTextureCache`, `ZoomableCanvasView`):** Added prioritized off-thread `ZoomArt-TileWorker` tile generation with epoch & scale-bucket cancellation, immediate stale/adjacent-bucket/prior-digest fallback compositing, idle adjacent-bucket warmup, tuned tile thresholds (`tileCacheStrokeThreshold = 250`, `tileCacheStudioStrokeThreshold = 120`), and `trimMemory` handling on `onTrimMemory`/`onLowMemory`. The default base budget is `14 MiB` (tight heap) / `24 MiB` (high RAM) and `ensureVisibleCapacity` grows it on demand toward a `32–64 MiB` hard cap (`maxMemory / 4`) so a full visible grid always fits.
- **Deep-Zoom Iterative Traversals, Precision & Limits (`DocumentLimits`, `ZoomLevel`, `Camera`, `DocumentValidation`, `DocumentCodec`):** Replaced recursive deep-zoom traversals (`ZoomLevel.depth`, `DocumentValidation.numbers`, `DocumentCodec.Parser`) with iterative passes, hardened `Camera.snapToLevel` (using `transformTo` for `<= 30`-hop walks and `BigDecimal` relative-ancestor math beyond 30 hops) + `cameraReadout` across `200+` levels, and introduced `DocumentLimits` (`85%` soft warning + hard limit notices).
- **Autonomous S Pen & Hot-Path Audit (`ZoomableCanvasView`, `StrokeTransforms`, `Selection`):** Added S Pen hover reticle (`onHoverEvent` / `drawHoverReticle`), preserved stylus tilt/azimuth/velocity in `StrokeTransforms`, fixed `ACTION_POINTER_DOWN` cleanup, and reduced per-frame render allocations.
- **Localization, Offline Guides & Verification:** Achieved 100% parity across **524 strings + 2 string-arrays** in `values`, `values-es`, `values-fr`, and `values-ar` (RTL), added localized `USER_GUIDE_{es,fr,ar}.md` packaged by `prepareUserGuide` / `UserGuideActivity`, and added `HudCustomizationAndQuickToolsTest` (`7` tests), `ZoomPipelineHardeningTest` (`10` tests), and expanded `DeviceSmokeTest` (`11` tests) + `DrawingFrameProfileTest` (`2` tests logging `fallbackHits` / `warmupRenders` per-workload deltas). **`326` unit & Robolectric tests across `42` suites**, `lintDebug` (0 errors), `lintRelease` (0 errors), `assembleDebug`, `assembleDebugAndroidTest`, `assembleRelease`, and `bundleRelease` passed (see [docs/RELEASE_HARDENING.md](docs/RELEASE_HARDENING.md)).

### Previous: Release hardening (items 2–7) & condensed top pill — December 2026

- **Condensed Top Pill Toolbar (`MainActivity`):** Applied `condense_top_pill.patch` to keep only **Hide/Show tools**, **Brush**, **Layers**, contextual **Delete**, and **More** directly on the top pill (while Lagoon and Left Brush Palette expose Undo/Redo, Selection, Transform, Fill, Guides, Symmetry, Predictive Stroke, and Brush Studio) so the toolbar fits compact screens without horizontal scrolling.
- **Process-Death Durability (`SessionWriter`, `SessionJournal`, `DurabilityFaultInjectionTest`):** Copy-on-write snapshot capture paired with incremental CRC32 write-ahead journaling (`SessionJournal`) for committed strokes, shapes, and smudges plus crash-recovery backup promotion; verified with 7 fault-injection unit tests.
- **Resumable Archive Jobs & Orphan Cleanup (`ArchiveJobManager`, `ArchiveJobService`, `ProjectLibrary`, `ArchiveJobTest`):** Persistent background `.zoomart` import/export job queue backed by `ArchiveJobService` (`BIND_JOB_SERVICE`), in-library progress/retry/cancel status card, and conservative orphan-asset pruning (`Clean unused`); verified with 4 archive-job tests.
- **Dense Drawing Performance (`RetainedTileCache`, `BrushTextureCache`, `StrokeIndex`, `DenseRenderingPerformanceTest`, `DrawingFrameProfileTest`):** Added bounded LRU caches for tinted grain shaders (`48`) and soft-dab radial gradients (`128`), allocation-free `StrokeIndex.queryVisibleLevelSet` spatial culling, bounded `512×512` `RetainedTileCache` (`8–24 MiB`) with exact bypass for live/non-normal/translucent/clipped/alpha-lock layers, `DrawingFrameProfileTest.mixedDualTextureGlazeProfile()`, and 4 performance/equivalence tests.
- **Localization & Accessibility (`strings_studio.xml`, `values-{es,fr,ar}`, `GlassStyle`, `AccessibilityAndLocalizationTest`):** Extracted studio and HUD copy to Android resources, translated all 458 strings and 2 arrays to Spanish, French, and Arabic (RTL), added `ExploreByTouchHelper` / `AccessibilityDelegateCompat` delegates across `LagoonMenuView`, `BrushPuckView`, `DynamicsCurveView`, and `LayersPanel.ActiveOpacityTrackView`, enforced 48dp minimum touch targets and WCAG AA >= 4.5:1 text contrast (`TEXT_SECONDARY` `#B0B8C2`, `LIGHT_INK_SECONDARY` `#555555`), and verified `fontScale = 2.0f` + all locales across 7 tests.
- **Multi-Window & Phone Matrix (`FloatingPanel`, `OverlayLayer`, `MainActivity`, `MultiWindowPhoneMatrixTest`, `DeviceSmokeTest`):** Added `FloatingPanel.reclampToParent()`, `OverlayLayer.reclampHudWidgets()` / `onSizeChanged()`, full `MainActivity` `onSaveInstanceState` / `restoreUiState` / `onMultiWindowModeChanged` + SAF flush, `DeviceSmokeTest.hybridHudLagoonPuckAndBrushStudioSmokeTest()`, and 11 matrix tests covering phone/split/tablet/RTL viewports, Activity recreation, IME insets, and SAF pause persistence.
- **Release Signing, Lint & CI Pipeline (`app/build.gradle.kts`, `keystore.properties.example`, `.gitignore`, `.github/workflows/android.yml`):** Added optional `keystore.properties` / `ZOOMART_UPLOAD_*` signing config, strict `lint` release checks, `-PrequireReleaseSigning=true` fail-fast guard, secret `.gitignore` rules, and `workflow_dispatch` / concurrency / optional base64 keystore decoding in GitHub Actions.
- **Verification:** **309 local unit & Robolectric tests across 40 suites**, `lintDebug`, `lintRelease`, `assembleDebug`, `assembleDebugAndroidTest`, `assembleRelease`, and `bundleRelease` pass with 0 errors (`-PrequireReleaseSigning=true` fails fast when upload credentials are absent); GitHub Actions CI run [48813286156](https://github.com/Strongfabandrepair/ZoomArt-Android/actions/runs/48813286156) passed (`verify`, `device-smoke (26)`, `device-smoke (36)`) and physical USB Samsung tablet `connectedDebugAndroidTest` passed across two runs (`6.46–8.88 ms` p50 on 10,000 strokes; `5.59–5.90 ms` p50 / `10.23–10.40 ms` p95 on 1,000 mixed dual-texture/glaze strokes). Manual S Pen/phone ergonomics, upload-key provisioning, and Play internal-track testing remain in [docs/RELEASE_HARDENING.md](docs/RELEASE_HARDENING.md).

### Previous: Sketchbook hybrid UI & Custom Brush Studio — December 2026

- **Corner Lagoon Marking Menu (`LagoonMenuView`):** Quarter-circle 6-wedge radial menu anchored bottom-left (with a left-handed bottom-right mirror option in Settings) supporting tap submenus, press-drag-release flick shortcuts, outside-arc touch passthrough, and one-tap fullscreen palette hide/show that keeps the Lagoon anchor accessible.
- **Floating Dual-Ring Brush Puck & Color Puck (`BrushPuckView`):** Draggable canvas overlay with horizontal size scrub + live center-viewport concentric preview, vertical opacity/flow scrub, center-tap Brush ↔ Eraser toggle, Color Puck mode (Hue ring + Saturation/Luminance scrub), and persisted position.
- **Top Floating Pill Toolbar & Left Brush Palette (`MainActivity`, `LeftBrushPaletteView`):** Minimalist floating toolbar and left vertical brush strip with expandable categorized Brush Library Drawer and bottom pinned Color Swatch + Colorless Blender toggle.
- **Custom Brush Engine & Brush Studio Modal (`BrushPreset`, `BrushTextureCache`, `DynamicsCurveView`, `BrushStudioModal`):**
  - Parametric, JSON-serializable `BrushPreset` model with 25 built-in Sketchbook-style presets across *Primary / Pencils*, *Markers* (including **Copic Blending Marker** with alpha-accumulation glaze mode), *Airbrushes & Paint*, and *Smudge, Blur & Erasers*.
  - Dual-texture stamp + seamless procedural grain pipeline (`Canvas`, `Cold Press Watercolor`, `Rough Tooth`, `Marker Bleed`, `Halftone`) in world-space or screen-space.
  - Interactive cubic Bezier stylus dynamics curves (`MotionEvent` Pressure, Tilt/Azimuth, Velocity → Size, Opacity, Flow, Scatter), start/end taper & tip sharpness, wet mix/paint load/dilution, HSB dab jitter, live interactive scratchpad, JSON import/export, and persistent custom presets.
- **Guides, Predictive Stroke, Radial Symmetry & 11-Mode Layer Stack:**
  - Interactive Straight Ruler, Ellipse Guide, French Curve (3 profiles), and Perspective Grid (`DrawingGuideState`).
  - Predictive Stroke Levels 1–5 live smoothing + straight-line, circle, ellipse, and arc recognition (`PredictiveStrokeEngine`).
  - Radial Symmetry (2–16 axes) alongside mirror/4-way symmetry with single atomic Undo/Redo.
  - Expanded `LayerBlend` to 11 modes (`Normal`, `Multiply`, `Screen`, `Overlay`, `Darken`, `Lighten`, `Color Dodge`, `Color Burn`, `Soft Light`, `Hard Light`, `Add/Glow`), undoable **Alpha Lock** and **Clipping Mask**, live miniature layer thumbnails, and a custom dark-glass active-layer opacity track in `LayersPanel`.
- **Brand Preservation:** All new overlays map strictly onto ZoomArt's orbital dark-glass tokens via `StudioOverlayTokens` without modifying `colors.xml`, `studio_theme.xml`, or `Brand`.
- **Verification baseline:** Passed **277 local unit & Robolectric tests** and `assembleDebug` (including `HybridStudioTest` and updated `GlassPanelTest`).

### Previous: gallery previews and drawing aids — 30 October 2026

- Studio artwork thumbnails, modification dates, name search, 24-card pagination and a capped private thumbnail cache.
- PNG framing preview with explicit Save/Cancel; completed PNG thumbnails and video poster frames where available.
- Remembered Hide tools / Show tools toolbar state in either dock orientation.
- View-centered left/right, top/bottom and four-way ink symmetry, live copies, one-step Undo/Redo and cancellation rollback; strokes exactly on a mirror axis are not double-deposited.
- Weighted trailing and finish-only smoothing alongside the rope stabilizer, shared with Ink Lab; workspace choices and strength persist.
- Verification: 267 local tests, nine isolated Galaxy Tab S9 FE smoke tests, debug/release APK assembly and debug lint passed. UI inspections covered gallery thumbnails, collapsed toolbar, aids menu and PNG preview.

### Previous: specialty brushes and persistent panel dismissal

- Expanded the built-in shelf from 9 to 24 brushes, with a labeled **Find a brush** picker.
- Added Technical pen, Expressive ink, Broad nib, Charcoal grain, Graphite shade, Pastel dust, Ink spatter, Mist, Stipple, Stitch, Stardust, Star chain, Foliage, Confetti and Dry chisel.
- Added round/star/leaf/chisel stamp rendering; new shapes persist in documents, archives and personal brush presets. Existing documents default to round stamps when the field is absent.
- Stylus contact closes floating panels immediately. The idle restore timer cannot reopen an explicitly dismissed panel; the dock still restores normally.
- Added the offline title-screen User Guide; Ink Lab Clear; shared stabilizer preview/smoothing/taper; corrected the stabilizer radius calculation and removed round calligraphy endpoint caps.
- Verification: **259 local tests**, debug/release APK builds and debug lint passed.

### Drawing and reliability

- Renderer, eraser, selection, pressure/brush and export corrections with regression coverage.
- Brush Atelier, real brush previews, scratchpad, replay, custom presets and fine controls.
- Background transactional session writer, stronger document validation, project checkpoints, recoverable trash and portable archives.
- Deeper bookmark interpolation and cancellation rollback for unfinished edits.
- More precise viewport culling and a bounded heap-aware outline cache.

### Interface and identity

- Contextual dock and selection actions, shared panel styling, improved layer cards and compact-window positioning.
- Animated orbital backgrounds with drawing/visibility/power safeguards and batched particles.
- Original 24-unit vector icons with consistent line weight, recognizable tool silhouettes and updated title/launcher branding.
- Adaptive launcher artwork plus an Android 13+ monochrome themed-icon layer.
- Corrected Pins helper text to describe stylus double-tap.

### Build and documentation

- Compile/target SDK 36, AGP 8.9.2, Gradle 9.7.1 and optimized unsigned release artifacts.
- CI definitions for build/lint/release artifacts and API 26/36 emulator smoke checks.
- Rewritten README and user guide, documentation index, brand guide and shareable vector catalog.
- Historical implementation notes are marked as historical rather than used as the current product guide.

### Earlier verification baseline

Branding snapshot: **255 local tests and all eight Galaxy Tab S9 FE device tests passed**. Debug APK, test APK, optimized release APK and release bundle build successfully. Debug/release lint report zero errors (98/100 warnings remain). Release readiness remains limited by dense-scene performance, incomplete accessibility/localization, process-death durability, actual phone/split-screen coverage, production signing and remote CI verification. See docs/RELEASE_HARDENING.md.

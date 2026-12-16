# Release hardening — updated December 2026

## Latest verification — Inter-Stroke & Popover Latency Fix (`main`, 16 December 2026)

- **`380` local unit & Robolectric tests across `43` suites passed** (`testDebugUnitTest`, 0 skipped, 0 failures, 0 errors), **`lintDebug`** (0 errors), **`lintRelease`** (0 errors), and clean non-debuggable signed **`assembleRelease`** (`-PrequireReleaseSigning=true`, `CN=ZoomArt Upload` SHA-256 `271489b4475a9df5ff9c775441e84e19abdb60c6e6b591840cb5cf3a70286d88`, `2,966,785` bytes) all succeeded.
- **Architectural Changes Verified (`RenderingRegressionTest`, `LayerOpsTest`, `GlassPanelTest`):**
  - *Sparse `256×256` per-layer tiled dry cache (`LayerBandCache`, `LayerData.contentRevision`, `ZoomableCanvasView`):* replaces full-viewport band bitmaps with independent sparse `256×256` tile sets keyed by `LayerData.id`/`contentRevision` backed by a pre-warmed transparent `tilePool` (`MAX_POOLED_TILES=32`, `PREWARM_POOL_TILES=8`); `ACTION_UP` touches only 1–4 intersecting tiles (`lastCommitTouchedTileCount`) while active-layer switch, visibility, opacity, blend, and rename perform `0` vector re-bakes.
  - *Non-blocking housekeeping (`SessionJournal`, `MainActivity`, `ZoomableCanvasView`):* `seqLock`/`ioLock` lock split decouples UI sequence assignment from background `fd.sync()`, `DocumentLimits` checks debounce (`450ms`) with `ACTION_DOWN` priority cancellation, `MutationEvent.SnapshotNeeded` debounces (`500ms`, flushed cleanly in `saveSession`/`queueSessionSave`/`onPause`/`launchImageImportSaf`), autosave defers while drawing, and `updateStripStates()` memoizes chip/badge drawables.
  - *O(1) `LayersPanel`, async `LayerThumbnailCache` & fast `BackdropSnapshotter` (`LayersPanel`, `BackdropSnapshotter`, `FloatingPanel`):* persistent `LayerRowHolder` reuse (`rowCreationCountForTest`), `refreshActiveSelectionOnly()` on layer radio click, `34dp` `LruCache` revision-keyed async thumbnails, and per-panel scratch `Bitmap` reuse + `SceneKey` deduplication + cached `RenderEffect`.
- **Dual-Device Hardware Latency Before vs. After (`DrawingFrameProfileTest#interStrokeAndPopoverLatencyProfile` + `RenderParityInstrumentedTest`):**
  - **Samsung Galaxy Tab S9 FE** (`SM_X510`, `R52X200E6LK`, Android 16 / API 36):
    - *Workload A (40 rapid strokes):* Janky frames `1 (2.50%) -> 0 (0.00%)`; `p50/p90/p95/p99 = 8/10/10/14 ms -> 5/6/7/7 ms`; `Slow bitmap uploads = 1 -> 0`; `Slow UI = 0 -> 0`; `actionUpTotal p50=1.721ms / p95=2.920ms`.
    - *Workload B (10 popovers + 20 layer switches):* Janky frames `47 (55.29%) -> 23 (23.96%)`; `p50/p90/p95/p99 = 40/97/117/250 ms -> 15/31/34/89 ms`; `Slow UI = 39 -> 6`; `layerSwitchClick = 53.704/86.621 ms -> 0.427/1.334 ms` (p50/p95); `layersRefresh p50 = 27.314 ms -> 0.452 ms`; `popoverShow = 4.837/5.121 ms -> 0.864/3.593 ms`; `backdropSnapshot = 4.391/4.607 ms -> 0.069/1.431 ms`; `layerThumbDraw p50 = 0.555 -> 0.107 ms`.
    - *Stress & Visual Parity:* `DrawingFrameProfileTest` `OK (4 tests)` (`interactive_320strokes` `p50=5.51ms, p95=7.37ms, jankPct=0.6%, missedMetrics=0`), `RenderParityInstrumentedTest` `OK (1 test)` (`hw_render_parity.png` & PNG export verified), SHA-256 artwork retention **`16/16` files matched 100%**.
  - **Samsung Galaxy Note 8** (`SM_N950U`, `ce081718958624350c7e`, Android 9 / API 28):
    - *Workload A (40 rapid strokes):* Janky frames `4 (10.00%) -> 0 (0.00%)`; `p50/p90/p95/p99 = 13/21/22/23 ms -> 9/11/11/14 ms`; `Slow bitmap uploads = 4 -> 0`; `Slow UI = 0 -> 0`; `actionUpTotal p50=4.424ms / p95=8.718ms` (`actionUpLimits p95=0.836 -> 0.116ms`, `journalLockWait p95=0.057 -> 0.017ms`).
    - *Workload B (10 popovers + 20 layer switches):* Janky frames `78 (90.70%) -> 55 (53.92%)`; `p50/p90/p95/p99 = 36/150/200/250 ms -> 17/36/46/150 ms`; `Slow UI = 36 -> 12`; `Slow issue draw = 36 -> 11`; `layerSwitchClick = 134.742/186.507 ms -> 1.497/4.725 ms` (p50/p95); `layersRefresh p50 = 72.800 ms -> 1.150 ms`.
    - *Stress & Visual Parity:* `DrawingFrameProfileTest` `OK (4 tests)`, `RenderParityInstrumentedTest` `OK (1 test)`, SHA-256 artwork retention **`4/4` files matched 100%**.
- **In-place signed release upgrade:** Uninstalled only `com.example.zoomart.test`, upgraded both USB devices in-place (`adb install -r`) to non-debuggable `app-release.apk` (`2,966,785` B), and verified clean `.TitleActivity` launch (`0` error/crash logcat entries).

## Previous verification — Puck shadow, corner icons, dynamic mode pill & unified `#4EDCE6` cyan icons (`main`, 14 December 2026)

- **`363` local unit & Robolectric tests across `43` suites passed** (`testDebugUnitTest`, 0 skipped, 0 failures, 0 errors), **`546` strings + `2` arrays at 100% 4-locale parity**, **`lintDebug`** (0 errors), **`lintRelease`** (0 errors), and clean non-debuggable signed **`assembleRelease`** (`-PrequireReleaseSigning=true`, `upload-keystore.jks` signature `fb6e8a2f`, `2,935,377` bytes) all succeeded.
- **Targeted UX, Puck, Mode-Pill & Unified Icon Regression (`WorkspaceFeaturesTest`, `GlassPanelTest`, `ReleaseIntegrityTest`):**
  - *Puck shadow & 3 restored corner icons (`BrushPuckView`):* `outlineProvider == null`, `elevation == 0f`, `translationZ == Z_MEDALLION * d`, lazily blurred 1/4-res alpha silhouette shadow inside `148dp` view bounds, and all 3 `#4EDCE6` corner controls (`MODE_TOGGLE` TL, `REPOSITION_HANDLE` TR, `QUICK_MENU` BR) verified inside their circular brass sockets.
  - *Dynamic global mode pill (`MainActivity.activeModeLabel`, `DrawingViewModel`, `BrushPanel`):* verifies actual brush preset / tool sub-mode formatting (`HB Pencil`, `Copic Blending Marker`, `Watercolor Wash`, `Smear`, `Fine Ink`, `Hard Eraser`, `Select · Marquee`, `Shape · Star`, `Pick`) and draw-only `· Pn` predictive assist suffix.
  - *Unified `#4EDCE6` cyan token (`colors.xml` `atelier_icon_cyan`, `GlassStyle.ICON_CYAN`, `StudioOverlayTokens`):* resolves cleanly to `#4EDCE6`, matching `PUCK_RING_OPACITY`, all 28 vector drawables, `LeftBrushPaletteView` (`◍`/`≋`), `LagoonMenuView`, panels/modals, `TitleActivity`, `ProjectLibraryActivity`, and `SettingsActivity` with dark jewel well contrast on active amber tiles.
- **Dual-device USB `DrawingFrameProfileTest` (`OK (2 tests)` on both devices, `gridBypass=0`, `0` app/shader crashes):**
  - **Samsung Galaxy Tab S9 FE** (`SM_X510`, `R52X200E6LK`, Android 16 / API 36 — **AGSL `RuntimeShader` tier**): `DrawingFrameProfileTest` (`2`) = **`OK (2 tests)`** (`26.483s`, `gridBypass=0`, `missedMetrics=0`): `1,000` strokes `p50=5.72 / p95=10.24 ms`; `10,000` strokes `p50=8.81 / p95=11.23 ms`; `mixed_1000strokes` `p50=5.47 / p95=7.06 ms`; `mixed_5000strokes` `p50=6.29 / p95=7.58 ms`; SHA-256 artwork parity **`17/17` files**.
  - **Samsung Galaxy Note 8** (`SM_N950U`, `ce081718958624350c7e`, Android 9 / API 28 — **Canvas bevel + StackBlur fallback tier**): `DrawingFrameProfileTest` (`2`) = **`OK (2 tests)`** (`26.589s`, `gridBypass=0`): `1,000` strokes `p50=8.58 / p95=18.53 ms`; `10,000` strokes `p50=4.56 / p95=9.41 ms` (`0` frames > 16.7ms); `mixed_1000strokes` `p50=8.19 / p95=16.51 ms`; `mixed_5000strokes` `p50=4.45 / p95=5.94 ms`; SHA-256 artwork parity **`5/5` files**.
- **In-place signed release upgrade & visual QA:** Upgraded both devices in-place (`adb install -r`) to non-debuggable `app-release.apk` (`signatures:[fb6e8a2f]`, `2,935,377` bytes), verified zero bottom shadow crescent at both top and bottom puck viewport positions, verified `HB Pencil` / `Copic Blending Marker` / `Select · Marquee` mode pills, and inspected `#4EDCE6` cyan icons across Title screen and HUD captures on both devices.

## Previous verification — Spatial 3D Depth & Atelier Visual Parity (`main`, 14 December 2026)

- **`361` local unit & Robolectric tests across `43` suites passed** (`testDebugUnitTest`, 0 skipped, 0 failures, 0 errors), and **`lintDebug`** (0 errors), **`lintRelease`** (0 errors), and clean non-debuggable signed **`assembleRelease`** (`-PrequireReleaseSigning=true`, `upload-keystore.jks` signature `fb6e8a2f`, `2,932,349` bytes) all succeeded.
- **Spatial 3D depth, API-tiered rendering & visual parity verification (`WheelGeometryTest`, `CompactLayoutTest`, `GlassPanelTest`, `StudioBackdropTest`, `ReleaseIntegrityTest`):**
  - *3D lighting, Z-elevation & API-tiered shaders/blur (`GlassStyle`, `AtelierChromeDrawable`, `AtelierShaders`, `AtelierBlur`, `Springs`, `OverlayLayer`):* Unified 315° bevel lighting, stratified Z-elevation (`0/6/10/14/20dp`), unclipped obsidian/teal shadows, physical `translationZ` spring press/lift (`0.95f` scale / `-2dp` drop, `+2dp` active lift), cross-API 1/4-res `AtelierBlur` StackBlur behind `TitleActivity`'s smoked-glass card (zero child blurring), and API 33+ cached AGSL `RuntimeShader` metallic brass sheen + Fresnel glass rim (frozen when `AtelierShaders.strokeActive` is true, falling back cleanly on API 28–32).
  - *HUD parity & corner wheel rim-clearance (`MainActivity`, `LeftBrushPaletteView`, `BrushPuckView`, `ZoomableCanvasView`, `LagoonMenuView`, `WheelGeometry`, `ColorWheelView`, `TitleActivity`):* Double-beveled left rail with diamond finials & recessed enamel wells, sculpted diamond-studded `Hide tools` pill, unclipped tablet top-bar chip labels (`Quick Tools` with zero ellipsis), integrated 4-lug astrolabe Brush Puck medallion (`132dp`, `Z=10dp`, removing detached black satellite circles), diamond-end-capped `0.1x · level 0` zoom capsule + `Brush · P4` badge, Lagoon sector labels (`File`, `Edit`, `Brush`, `Guides`, `View`, `UI`) positioned strictly outside the brass rim inside dark scrim capsules with feathered radial drop shadow, full stardust nebula hero (`zoomart_hero_nebula.webp`), 3D brushed-gold `ZoomArt` wordmark (`zoomart_wordmark.webp`), and `9dp` rounded frosted-teal title buttons.
- **Dual-device USB `DrawingFrameProfileTest` (`OK (2 tests)` on both devices, `gridBypass=0`, `0` shader/crash/ANR errors):**
  - **Samsung Galaxy Tab S9 FE** (`SM_X510`, `R52X200E6LK`, Android 16 / API 36 — **AGSL `RuntimeShader` tier**): `DrawingFrameProfileTest` (`2`) = **`OK (2 tests)`** (`26.315s`, `gridBypass=0`, `missedMetrics=0`): `1,000` strokes `p50=7.35 / p95=10.63 ms`; `10,000` strokes `p50=6.83 / p95=10.49 ms`; `mixed_1000strokes` `p50=6.00 / p95=9.74 ms`; `mixed_5000strokes` `p50=8.56 / p95=10.03 ms`.
  - **Samsung Galaxy Note 8** (`SM_N950U`, `ce081718958624350c7e`, Android 9 / API 28 — **Canvas bevel + StackBlur fallback tier**): `DrawingFrameProfileTest` (`2`) = **`OK (2 tests)`** (`26.343s`, `gridBypass=0`): `1,000` strokes `p50=7.86 / p95=16.13 ms`; `10,000` strokes `p50=4.68 / p95=9.83 ms` (`0` frames > 16.7ms); `mixed_1000strokes` `p50=8.09 / p95=15.33 ms`; `mixed_5000strokes` `p50=4.50 / p95=6.38 ms`.
- **Dual-device bit-for-bit artwork retention, in-place signed release upgrade & final visual QA:** Restored pre-test project tar backups with **100% SHA-256 parity** (`17/17` files on Tab S9 FE, `5/5` files on Note 8), uninstalled `com.example.zoomart.test`, upgraded both devices in-place (`adb install -r`) to non-debuggable signed `app-release.apk` (`signatures:[fb6e8a2f]`, `2,932,349` bytes), confirmed `0` shader/crash/ANR logcat errors on both API 36 and API 28, and verified `TitleActivity`, `MainActivity`, and expanded bottom-left Lagoon screenshots on both devices.

## Previous verification — Atelier Gold/Teal brand refactor, unified icons, tactile motion & dual-device QA (`main`, 14 December 2026)

- **`357` local unit & Robolectric tests across `43` suites passed** (`testDebugUnitTest`, 0 skipped, 0 failures, 0 errors), and **`lintDebug`** (0 errors), **`lintRelease`** (0 errors), and clean non-debuggable signed **`assembleRelease`** (`-PrequireReleaseSigning=true`, `upload-keystore.jks` signature `fb6e8a2f`, `2,016,307` bytes) all succeeded.
- **Atelier brand, icon, chrome & motion verification (`StudioBackdropTest`, `GlassPanelTest`, `AccessibilityAndLocalizationTest`, `ReleaseIntegrityTest`, `CompactLayoutTest`, `PanelGeometryTest`):**
  - *Nano Banana 3 brand assets & adaptive launcher:* `zoomart_icon_512.png`, `zoomart_icon_180.png`, `ic_launcher_foreground_art.png` (center-padded inside the 66% adaptive icon safe zone), `studio_impasto_backdrop.webp`, `hud_puck_medallion_bezel.webp`, `hud_lagoon_astrolabe_trim.webp`, `brand/` web icons, and `docs/brand/zoomart-banner*.jpg`, plus all `28` unified `24dp` (`1.7`-unit stroke) `ic_*.xml` VectorDrawables, `ic_studio_mark.xml`, `ic_launcher_monochrome.xml`, `zoomart-mark.svg`, and `icon-catalog.svg` verified to inflate and resolve cleanly (`ReleaseIntegrityTest`).
  - *Responsive brass/enamel chrome & Reduce Motion (`AtelierChromeDrawable`, `StudioOverlayTokens`, `GlassStyle`, `Springs`, `FloatingPanel`):* full ornate double-bevel brass framing + enamel stardust on tablet viewports stepping down cleanly to slim brass hairline + corner studs on compact phones; interruptible `SpringAnimation` (`0.94f` press scale, `showPopFromAnchor`, `nudgeIcon`, `crossfadeTint`, transient `View.LAYER_TYPE_HARDWARE` released on settle) with deterministic instant-snap fallback under `Springs.enabled()` / `ANIMATOR_DURATION_SCALE = 0`.
- **Dual-device USB instrumentation (`OK (13 tests)` on each device, `gridBypass=0`, `0` crashes/ANRs):**
  - **Samsung Galaxy Tab S9 FE** (`SM-X510`, `R52X200E6LK`, Android 16): `DrawingFrameProfileTest` (`2`) + `DeviceSmokeTest` (`11`) = **`OK (13 tests)`** (`31.031s`): `1,000` strokes `p50=13.14 / p95=14.15 ms` (`9,433` hits, `68` misses, `0` bypass); `10,000` strokes `p50=8.25 / p95=10.62 ms` (`8,246` hits, `62` misses, `0` bypass); `mixed_1000strokes` `p50=5.98 / p95=9.15 ms` (`8,070` hits, `61` misses, `0` bypass); `mixed_5000strokes` `p50=5.69 / p95=6.54 ms` (`2,871` hits, `26` misses, `0` bypass); software render `cold=193.21 ms / median=1.64 / p95=1.95 ms`.
  - **Samsung Galaxy Note 8** (`SM-N950U`, `ce081718958624350c7e`, Android 9): `DrawingFrameProfileTest` (`2`) + `DeviceSmokeTest` (`11`) = **`OK (13 tests)`** (`32.132s`): `1,000` strokes `p50=11.69 / p95=23.68 ms` (`7,048` hits, `82` misses, `0` bypass); `10,000` strokes `p50=4.51 / p95=15.23 ms` (`5,793` hits, `72` misses, `0` bypass); `mixed_1000strokes` `p50=7.67 / p95=14.87 ms` (`6,186` hits, `74` misses, `0` bypass); `mixed_5000strokes` `p50=7.56 / p95=8.95 ms` (`2,906` hits, `35` misses, `0` bypass); software render `cold=354.81 ms / median=1.34 / p95=1.57 ms`.
- **Dual-device scoped Monkey, bit-for-bit artwork restoration & release QA:** Executed `monkey -p com.example.zoomart -s 20261214 --throttle 50 --pct-syskeys 0 --kill-process-after-error -v -v 2500` (`exit=0`, `2,500` events, **0 crashes, 0 ANRs, 0 `CrashGuard` dumps** on both devices), restored pre-test tar backups with **100% SHA-256 parity** (`16/16` files on Tab S9 FE, `5/5` files on Note 8), uninstalled only `com.example.zoomart.test`, upgraded both devices in-place (`adb install -r`) to non-debuggable `app-release.apk` (`signatures:[fb6e8a2f]`), and verified `TitleActivity`, resumed `MainActivity` user artwork, and `ProjectLibraryActivity` screenshots + clean logcat on both devices.

## Previous verification — Overlay safe-dismissal audit & dual-device signed release upgrade (`main`, 13 December 2026)

- **`353` local unit & Robolectric tests across `43` suites passed** (`testDebugUnitTest`, 0 skipped, 0 failures, 0 errors), and **`lintDebug`** (0 errors), **`lintRelease`** (0 errors), and clean non-debuggable signed **`assembleRelease`** (`-PrequireReleaseSigning=true`, `upload-keystore.jks` signature `fb6e8a2f`) all succeeded.
- **Safe-dismissal hardening verified across suites (`GlassPanelTest`, `WorkspaceFeaturesTest`, `P3ShapesTest`, `P4ImageUiTest`, `P2LayersTest`, `CompactLayoutTest`, `PanelGeometryTest`, `PersistenceRegressionTest`):**
  - *Shared `FloatingPanel` chrome:* `48×48dp` RTL-safe (`Gravity.TOP or Gravity.END`) upper-end **✕** close button inherited by all 6 tool panel shells (`BrushPanel`, `ShapesPanel`, `BlendPanel`, `LayersPanel`, `ImagePanel`, `PinsPanel`), omitted on `Kind.DOCK`, consuming full touch sequences (`ACTION_DOWN`..`ACTION_UP`) and hover events with zero canvas bleed-through.
  - *Modal/dialog **Cancel** & rollback:* `BlendPanel`, `ShapesPanel`, `BrushStudioModal`, `HudCustomizeModal` (inline + `SettingsActivity` dialog), `ColorPickerDialog`, Color Wheel dialog, and Flood Fill dialog revert uncommitted live edits and restore prior tools/colors on **Cancel**, **✕**, outside scrim tap, or Back/`KEYCODE_ESCAPE`; `BrushPanel` picker, `showDrawingAids()`, active project options (`ProjectLibraryActivity`), and Guide Topics (`UserGuideActivity`) expose explicit **Cancel** buttons; resource parity expanded to **545 strings + 2 string-arrays** across `values`, `values-es`, `values-fr`, and `values-ar`.
- **Dual-device in-place upgrade & artwork retention:** Installed release-signed updates in-place (`adb install -r`, zero `uninstall`/`pm clear`) on **Samsung Galaxy Tab S9 FE** (`R52X200E6LK`, Android 16) and **Samsung Galaxy Note 8** (`ce081718958624350c7e`, Android 9); verified pre/post-launch SHA-256 integrity across all artwork files (`16/16` project/session/import files on Tab S9 FE, `3/3` on Note 8) and clean non-debuggable `.TitleActivity` launch (`0` crash/ANR logs on both devices).

## Previous verification — UX hardening, predictive shapes & dual-device signed release Monkey pass (`main`, 13 December 2026)

- **`340` local unit & Robolectric tests across `43` suites passed** (`testDebugUnitTest`, 0 skipped, 0 failures, 0 errors), and **`lintDebug`** (0 errors), **`lintRelease`** (0 errors), and clean non-debuggable signed **`assembleRelease`** (`-PrequireReleaseSigning=true`, `upload-keystore.jks` signature `fb6e8a2f`) all succeeded.
- **UX & shape engine updates verified in unit tests (`GlassPanelTest`, `CompactLayoutTest`, `PanelGeometryTest`, `P3ShapesTest`, `WorkspaceFeaturesTest`, `MultiWindowPhoneMatrixTest`, `PersistenceRegressionTest`):**
  - *Canvas-only stylus hover reticle (`OverlayLayer.containsHudAt`, `ZoomableCanvasView`, HUD views):* suppresses the hover cursor across Top Pill, Left Brush Palette, Brush Puck, Lagoon arc, Active Mode badge, all `FloatingPanel`s, and open modals/popovers, clearing cleanly on HUD entry and `ACTION_HOVER_EXIT`.
  - *Compact left toolbar autosizing (`HudResponsivePolicy`, `LeftBrushPaletteView`):* synchronized `9–10sp` bounded `AppCompatTextView` uniform autosizing on compact widths (`360dp`/`411dp` portrait & landscape) with zero truncation, preserving `9.5sp` / `52dp×48dp` tablet slots unchanged.
  - *Predictive polygons & stars (`PredictiveStrokeEngine`):* classifies `TRIANGLE`, `RECTANGLE`, `POLYGON`, and `STAR` (10-vertex outline & 1-stroke pentagram) across Levels 2–5 including Level 5 without collapsing shapes into circles/ovals while keeping scribbles `FREEHAND`.
  - *Shape modal actions & Active Mode badge (`ShapesPanel`, `MainActivity`, `strings_studio.xml`):* explicit **Cancel** / **Done** actions on `ShapesPanel` with state/preview rollback, highlighted active toolbar chips, a persistent `Active Mode` HUD badge (expanding `OverlayLayer` to 14 children), and **537 strings + 2 string-arrays** at 100% 4-locale parity (`values`, `values-es`, `values-fr`, `values-ar`).
- **Dual-device in-place upgrade & 4,000-event Monkey stress pass:**
  - Verified bit-for-bit artwork backup (`17` files on **Samsung Galaxy Tab S9 FE** `R52X200E6LK`, Android 16; `5` files on **Samsung Galaxy Note 8** `ce081718958624350c7e`, Android 9), in-place upgrades (`adb install -r` preserving user artwork), `monkey -p com.example.zoomart -s 20261213 --throttle 50 --pct-syskeys 0 --pct-touch 35 --pct-motion 35 --pct-nav 5 --pct-majornav 5 --pct-appswitch 10 --pct-anyevent 10 --kill-process-after-error -v -v 4000` (`exit=0`, `4,000` events, **0 crashes, 0 ANRs, 0 `CrashGuard` dumps** on both devices), post-Monkey bit-for-bit artwork restoration (SHA-256 matched 100%), and clean non-debuggable signed release upgrade + launch verification on both devices.

## Previous verification — Tab S9 FE QA fixes, Section 7 polish & signed release (`main`, 13 December 2026)

- **`332` local unit & Robolectric tests across `43` suites passed** (`testDebugUnitTest`, 0 skipped, 0 failures, 0 errors), and **`lintDebug`** (0 errors), **`lintRelease`** (0 errors), signed **`assembleRelease`**, and signed **`bundleRelease`** (`-PrequireReleaseSigning=true` with `apksigner verify` SHA-256 `27:14:89:B4:…:6D:88`) all succeeded.
- **`QaChecklistRegressionTest` (`6` tests):** verifies band-free Copic glaze layering, Wet Oil soft edges + seamless canvas grain + tile-cache parity, zero-circle HB Pencil rendering zoomed `50×` at `0` scatter, responsive wrapped vertical dock sizing, draggable/clamped `LeftBrushPaletteView` repositioning + leftward drawer flip, and 15s autosave updates to linked manually saved projects without overwriting after **Start New**.
- **Tab S9 FE QA 1.6 & Section 7 fixes:**
  - *Dual-texture & glaze (`BrushTextureCache`, `ZoomableCanvasView`, `BrushPreset`):* stroke-level `saveLayer` + world-space `DST_IN` grain masking, smooth woven canvas grain tile, soft rounded chisel geometry, scale-aware continuous vector ribbons (`buildDynamicOutlinePath`) for zero/low-scatter round brushes under zoom, and `HB Pencil` default `scatterWorld = 0f`.
  - *Vertical dock & repositionable Left Brush Palette (`MainActivity`, `LeftBrushPaletteView`, `OverlayLayer`, `HudResponsivePolicy`):* 2-line wrapped `Hide/Show tools` toggle, content-hugging `ScrollView` height without empty space, automatic dock orientation rebuild in `onResume()`, and top grip drag handle on `LeftBrushPaletteView` with `zoomart_panels` persistence, viewport clamping, and automatic leftward drawer flip.
  - *Linked project autosave (`AppSettings`, `SessionWriter`, `ProjectLibrary`, `ProjectLibraryActivity`, `MainActivity`):* first manual save (Studio `Save copy` or Lagoon `File -> Save Session` / flick) or opening a library drawing links `active_project_path` so 15s autosave and pause saves update that saved file alongside `zoomart_session.json`; **Start New** or deleting/trashing clears the link.

## Previous PR verification — Customizable HUD, Quick Tools & Async Zoom Tiling (PR #1 merged to `main`)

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

## Deep-Zoom Engine Hardening, Dual-Mode Eraser & Selective Left-Rail Hide Benchmark (December 2026)

Dual-device physical USB `DrawingFrameProfileTest` (including the 3-layer 320-stroke interactive stylus pencil/marker/erase stress workload) and `RenderParityInstrumentedTest` (`OK (4 tests)` on both devices, matching release keystore `fb6e8a2f`, `gridBypass=0`, `missedMetrics=0`, and **100% SHA-256 artwork retention** `16/16` on Tab S9 FE + `3/3` on Note 8):

| Workload / Metric | Tab S9 FE (`R52X200E6LK`, Android 16) Baseline -> After | Galaxy Note 8 (`ce081718958624350c7e`, Android 9) Baseline -> After |
|---|---|---|
| `interactive_320strokes` (p50 / p95 / p99) | `4.88 / 53.36 / 64.61 ms` -> `11.60 / 14.61 / 16.77 ms` | `5.63 / 136.50 / 160.15 ms` -> `13.85 / 34.41 / 41.36 ms` |
| `interactive_320strokes` jank% | `20.8%` -> **`1.3%`** | `21.0%` -> `35.7%` (tail p95 **-75%**, p99 **-74%**) |
| `interactive_320strokes` native heap (start / peak / end) | `102.31 / 128.25 / 46.24 MB` -> `112.95 / 151.70 / 151.69 MB` | `85.24 / 108.84 / 42.03 MB` -> `76.46 / 77.16 / 77.06 MB` |
| `1,000` strokes (p50 / p95) | `5.60 / 8.81 ms` -> `8.21 / 10.92 ms` (`2` > 16.7) | `8.27 / 22.99 ms` -> `7.56 / 12.12 ms` (`4` > 16.7) |
| `10,000` strokes (p50 / p95) | `9.32 / 12.59 ms` -> `9.33 / 11.73 ms` (`2` > 16.7) | `8.21 / 18.42 ms` -> `5.11 / 24.66 ms` (`34` > 16.7) |
| `mixed_1000strokes` (p50 / p95) | `6.34 / 10.30 ms` -> `6.20 / 10.00 ms` | `8.39 / 18.69 ms` -> `4.75 / 9.87 ms` |
| `mixed_5000strokes` (p50 / p95) | `5.90 / 6.79 ms` -> `8.57 / 9.96 ms` | `4.56 / 6.54 ms` -> `4.64 / 6.88 ms` |

`RenderParityInstrumentedTest` confirmed hardware parity across 210 black pencil strokes (rich black, zero gray fade), 210 orange Copic markers (continuous un-dashed glaze strokes), crisp `DST_OUT` masking holes without cutting lower layers, and fixed analytic vector slice splits. **`375` unit & Robolectric tests**, `lintDebug` (0 errors), and `lintRelease` (0 errors) pass under **JDK 21** (`-Dorg.gradle.java.home="C:\Program Files\Android\openjdk\jdk-21.0.13.1"`, required by Robolectric ASM classfile parsing when host default JDK is newer).

## Remaining release work (external / manual)

All automated checks on `main` — `353` local unit & Robolectric tests across `43` suites, `lintDebug` (0 errors), `lintRelease` (0 errors), clean signed `assembleRelease` (`-PrequireReleaseSigning=true` + local `upload-keystore.jks`), in-place dual-device upgrades with SHA-256 artwork retention, and dual-device USB signed-release 4,000-event Monkey runs — are green. Remaining external / manual steps:

1. **(Done for commit `f3528e7`, see the re-verification table above; repeat `connectedDebugAndroidTest` after render-path edits when capturing updated frame timings.)** **Physical dual-device USB `connectedDebugAndroidTest` & per-device `DrawingFrameProfileTest` comparison (Samsung Galaxy Tab S9 FE + Samsung Galaxy Note 8):** Attach both USB devices, confirm serials via `adb devices -l`, and execute the full `13`-test instrumentation suite (`DeviceSmokeTest` [11] + `DrawingFrameProfileTest` [2]) individually on each device. **Before installing a debug test build over a release build, back up existing artwork first** (or run against matching signing); save prior-build reports (`adb -s DEVICE_SERIAL shell "run-as com.example.zoomart sh -c 'cat cache/frame_profile_*.txt cache/mixed_frame_profile_*.txt'" > baseline_DEVICE_SERIAL.txt`), then compare per-device p50, p95, and cache counters.
2. **Manual S Pen, phone & layout-clamping ergonomic pass:** Re-verify checklist item **1.6** (Copic glaze & Wet Oil) and Section 7 items on Galaxy Tab S9 FE (`R52X200E6LK`), and complete the full manual Note 8 (`ce081718958624350c7e`) pass in [docs/qa/s_pen_dual_device_checklist.md](qa/s_pen_dual_device_checklist.md).
3. **CI secrets & Play internal track:** A local 4096-bit PKCS12 upload key is provisioned (`upload-keystore.jks`, SHA-256 `27:14:89:B4:47:5A:9D:F5:FF:9C:77:54:41:E8:4E:19:AB:DB:60:C6:E6:B5:91:84:0C:B5:CF:3A:70:28:6D:88`) and backed up offline; if CI should also sign releases, populate the 4 `ZOOMART_UPLOAD_*` GitHub Actions secrets via `scripts/provision-upload-key.sh --github Strongfabandrepair/ZoomArt-Android` (or `gh secret set`), register the certificate with Play Console, and complete Play internal-track upgrade testing.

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

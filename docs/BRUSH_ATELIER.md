# Custom Brush Studio & Brush Atelier — current implementation

## Brush engine & preset library (`BrushPreset`, `BrushSpec`, `BrushTextureCache`)

ZoomArt implements a parametric, JSON-serializable brush engine designed to preserve crisp world-space precision across infinite zoom levels while offering Procreate / Sketchbook Pro studio customization:

- **25 Built-in Sketchbook-style Presets (`BrushLibraryCatalog`):** Organized into 4 categories accessible from `LeftBrushPaletteView` and `BrushStudioModal`:
  - **Primary / Pencils (8):** Technical Pencil, HB Pencil, 2B Pencil, Charcoal, Pastel, Fountain Pen, Ballpoint Pen, Inking Pen.
  - **Markers (4):** Chisel Tip Marker, Fine Tip Marker, Brush Marker, **Copic Blending Marker** (true alpha-accumulation `glazeMode`).
  - **Airbrushes & Paint (7):** Soft Airbrush, Hard Airbrush, Watercolor Wash, Wet Oil Brush, Acrylic Flat, Gouache, Palette Knife.
  - **Smudge, Blur & Erasers (6):** Smear, Blend, Blur, Sharpen, Hard Eraser, Soft Kneaded Eraser.
- **Custom Presets & JSON Import/Export (`BrushPresetCodec`):** User-created or duplicated brushes live under the `CUSTOM` category, persist via `AppSettings.getCustomBrushPresetsJson`, and export/import as clean dependency-free JSON.
- **Backward-Compatible Brush Atelier:** The classic `BrushPanel` shelf (24 legacy presets + **Ink Lab** scratchpad + **Replay** + up to 32 device-local Atelier presets) remains intact and synchronized with the active `BrushSpec`.

## Dual-texture stamp & grain pipeline

All new studio properties on `BrushSpec` are additive and defaulted so simple vector strokes stay on the fast outline/ribbon path. When `BrushSpec.usesStudioStampPipeline()` is true, `ZoomableCanvasView.drawStudioStampStroke` renders strokes with:

1. **Shape & Spacing:** Procedural radial falloff (`hardness`), elliptical aspect (`roundness`), spacing (`spacingWorld`), scatter (`scatterWorld`), rotation jitter (`rotationJitterDeg`), tangent alignment (`followDirection`), `StampShape` (`ROUND`, `STAR`, `LEAF`, `CHISEL`), and optional custom alpha stamp bitmap (`customStampId`).
2. **Seamless Grain (`BrushTextureCache`):** Procedural 128×128 tileable textures (`CANVAS`, `COLD_PRESS_WATERCOLOR`, `ROUGH_TOOTH`, `MARKER_BLEED`, `HALFTONE`) with synchronized bounded LRU caches for tinted/alpha grain `BitmapShader`s (`48`) and soft-dab `RadialGradient`s (`128`), supporting `grainScale`, `grainDepth`, `grainContrast`, and `grainWorldSpace` (world-space scales naturally with zoom; screen-space locks paper grain to display pixels). Grain is applied via a stroke-level world-space `DST_IN` mask so textured dabs keep soft feathered edges without checkerboard or per-dab seam artifacts.
3. **Stylus Dynamics (`DynamicsCurve` + `StrokePoint`):** Touch-editable and Switch Access/TalkBack-accessible cubic Bezier curves (`DynamicsCurveView`) mapping `MotionEvent` **Pressure**, **Tilt (`AXIS_TILT`)**, **Azimuth (`AXIS_ORIENTATION`)**, and **Velocity** to **Size**, **Opacity**, **Flow**, and **Scatter**. Zero/low-scatter round brushes (such as `HB Pencil` with `scatterWorld = 0f`) use a continuous variable-width vector ribbon (`buildDynamicOutlinePath`) and scale-aware spacing minimums so deep zoom never exposes individual circles.
4. **Taper:** `taperStart`, `taperEnd`, and `tipSharpness` profile curve applied along normalized stroke arc length.
5. **Wet Mix & Color Dynamics:** `paintLoad`, `wetMix`, `dilution`, Copic-style `glazeMode` (smooth stroke-level alpha accumulation with rounded chisel dabs), and per-dab deterministic HSB variation (`hueJitter`, `saturationJitter`, `brightnessJitter`). When scenes reach `>= 250` visible committed strokes (or `>= 120` studio-pipeline strokes), `ZoomableCanvasView` pairs dual-texture brushes with the `512×512` `RetainedTileCache` (bypassed automatically where `glazeMode`, non-normal layer blends, clipping masks, or alpha locks require exact per-pass compositing).

## Custom Brush Studio Modal (`BrushStudioModal`, `DynamicsCurveView`)

- Centered dark-glass modal styled with `StudioOverlayTokens` featuring 4 tabs: **Properties**, **Texture**, **Dynamics**, and **Wet Mix**.
- Includes a live interactive **Scratchpad (`StudioScratchpadView`)** reusing `BrushTextureCache` soft-dab gradients so brush edits can be felt before committing, plus viewport-responsive sizing (`onSizeChanged`), scrollable tab/footer bars for compact windows and large `fontScale`, and `MainActivity` recreation state restoration (`restoreState`).
- Actions: **Reset to Default**, **Import/Export JSON**, **Duplicate**, **Save Brush**, and **Done**.

## Persistence & document compatibility

- `DocumentCodec` serializes all non-default studio fields compactly into document JSON and restores them losslessly. Missing fields in older documents fall back cleanly to defaults (`GrainTexture.NONE`, `DynamicsCurve.LINEAR`, `hardness = 1f`, `roundness = 1f`, `stampShape = ROUND`), preserving backward compatibility with existing `.zoomart` archives.

## Panel lifecycle

- Stylus or stylus-eraser contact on the canvas immediately dismisses floating `FloatingPanel` shells until reopened explicitly; `FloatingPanel.reclampToParent()` keeps open panels on-screen during split-screen resize and rotation without overwriting persisted fullscreen coordinates.
- Auto-hide fades the top dock and HUD overlays during active strokes/pinches and restores them ~600 ms after idle; fullscreen UI toggle (`LagoonMenuView` wedge 6) hides all floating palettes while keeping the Lagoon accessible.

## Verification

- Covered by `QaChecklistRegressionTest` (Copic glaze, Wet Oil soft edges/canvas grain/tile parity, zoomed HB Pencil), `HybridStudioTest`, `DenseRenderingPerformanceTest` (shader/gradient LRUs, allocation-free `StrokeIndex.queryVisibleLevelSet`, pixel-exact `RetainedTileCache` equivalence across mixed glaze/grain layers), `AccessibilityAndLocalizationTest` (`DynamicsCurveView` & modal accessibility/localization), and `MultiWindowPhoneMatrixTest` alongside all Atelier, stamp, and codec regression tests (**332 local unit & Robolectric tests across 43 suites passing**).
- Post-fix physical USB dual-device `DrawingFrameProfileTest` benchmarks (`f3528e7`) on Galaxy Tab S9 FE (`6.58 ms` p50 / `9.30 ms` p95 at 1,000 mixed strokes; `8.23 ms` p50 / `11.75 ms` p95 at 5,000 mixed strokes) and Galaxy Note 8 (`7.92 / 13.96 ms` and `3.89 / 5.04 ms`), plus manual S Pen QA follow-up status, are tracked in [Release hardening](RELEASE_HARDENING.md).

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
2. **Seamless Grain (`BrushTextureCache`):** Procedural 128×128 tileable textures (`CANVAS`, `COLD_PRESS_WATERCOLOR`, `ROUGH_TOOTH`, `MARKER_BLEED`, `HALFTONE`) with `grainScale`, `grainDepth`, `grainContrast`, and `grainWorldSpace` (world-space scales naturally with zoom; screen-space locks paper grain to display pixels).
3. **Stylus Dynamics (`DynamicsCurve` + `StrokePoint`):** Touch-editable cubic Bezier curves mapping `MotionEvent` **Pressure**, **Tilt (`AXIS_TILT`)**, **Azimuth (`AXIS_ORIENTATION`)**, and **Velocity** to **Size**, **Opacity**, **Flow**, and **Scatter**.
4. **Taper:** `taperStart`, `taperEnd`, and `tipSharpness` profile curve applied along normalized stroke arc length.
5. **Wet Mix & Color Dynamics:** `paintLoad`, `wetMix`, `dilution`, Copic-style `glazeMode`, and per-dab deterministic HSB variation (`hueJitter`, `saturationJitter`, `brightnessJitter`).

## Custom Brush Studio Modal (`BrushStudioModal`, `DynamicsCurveView`)

- Centered dark-glass modal styled with `StudioOverlayTokens` featuring 4 tabs: **Properties**, **Texture**, **Dynamics**, and **Wet Mix**.
- Includes a live interactive **Scratchpad (`StudioScratchpadView`)** backed by the same dual-texture stamp renderer so brush edits can be felt before committing.
- Actions: **Reset to Default**, **Import/Export JSON**, **Duplicate**, **Save Brush**, and **Done**.

## Persistence & document compatibility

- `DocumentCodec` serializes all non-default studio fields compactly into document JSON and restores them losslessly. Missing fields in older documents fall back cleanly to defaults (`GrainTexture.NONE`, `DynamicsCurve.LINEAR`, `hardness = 1f`, `roundness = 1f`, `stampShape = ROUND`), preserving backward compatibility with existing `.zoomart` archives.

## Panel lifecycle

- Stylus or stylus-eraser contact on the canvas immediately dismisses floating `FloatingPanel` shells until reopened explicitly.
- Auto-hide fades the top dock and HUD overlays during active strokes/pinches and restores them ~600 ms after idle; fullscreen UI toggle (`LagoonMenuView` wedge 6) hides all floating palettes while keeping the Lagoon accessible.

## Verification

- Covered by `HybridStudioTest` (`brushLibraryCoversAllSketchbookCategoriesAndCopicGlazeMode`, `brushPresetJsonRoundTripPreservesAllStudioParameters`, `dynamicsCurvesMatchEndpointsAndResponseShapes`) alongside all existing Atelier, stamp, and codec regression tests (**277 local tests passing**).
- Hardware S Pen latency profiling and mixed heavy-texture dense-scene benchmarks remain open release work (see [Release hardening](RELEASE_HARDENING.md)).

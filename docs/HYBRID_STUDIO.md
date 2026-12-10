# Hybrid Studio & Custom Brush Engine Architecture

ZoomArt pairs its nested local-frame infinite-zoom canvas with a **Sketchbook Tablet + Sketchbook Pro hybrid UI** and a parametric **Custom Brush Studio**—built entirely in programmatic Kotlin Android Views and mapped onto ZoomArt's orbital dark-glass palette.

---

## 1. Visual Hierarchy & Gesture Isolation

```
Activity content FrameLayout (2 children — strict gesture isolation)
├── ZoomableCanvasView                  Full-bleed infinite-zoom scene renderer + touch/stylus router
│     └── onDraw: drawScene (11 blend modes, alpha lock, clipping mask)
│               + drawSelectionOverlay (marquee / lasso / magic wand)
│               + drawDrawingGuide (ruler / ellipse / French curve / perspective grid)
│               + drawSymmetryAxes (mirror / 4-way / radial 2..16 axes)
│               + drawLazyOverlay + drawPuckPreviewHud + drawZoomReadout
└── OverlayLayer (FrameLayout)          Non-clickable sibling above canvas; passes unconsumed touches through
      ├── FloatingPanel "ToolbarDock"   Top-center minimalist pill toolbar (Kind.DOCK)
      ├── FloatingPanel x 6             Draggable frosted-glass tool shells (Brush, Layers, Pins, Shapes, Blend, Image)
      ├── LeftBrushPaletteView          Left-edge vertical quick-slot strip + expandable Brush Library Drawer
      ├── BrushPuckView                 Draggable dual-ring Brush Puck / Color Puck overlay
      ├── LagoonMenuView                Bottom-left (or mirrored bottom-right) 6-wedge radial marking menu
      └── BrushStudioModal              Centered tabbed Custom Brush Studio editor + live scratchpad
```

- **Gesture isolation:** `OverlayLayer` never consumes touches itself. `LagoonMenuView` returns `false` for touches outside its quarter-circle arc; `BrushPuckView` returns `false` outside its outer ring and corner tabs; `BrushStudioModal` is `View.GONE` until opened. Stylus strokes and multi-touch pinch-zoom/pan gestures on the canvas never conflict with HUD controls.
- **Fullscreen UI toggle:** `OverlayLayer.setAllPalettesHidden(hidden)` hides the top toolbar, open shells, left palette, and Brush Puck while keeping `LagoonMenuView` (`keepVisibleOnUiHide = true`) accessible in the corner.

---

## 2. Semantic Overlay Tokens (`StudioOverlayTokens`)

`app/src/main/java/com/example/zoomart/ui/glass/StudioOverlayTokens.kt` derives every hybrid HUD surface, border, wedge, and puck ring from ZoomArt's existing orbital brand tokens (`Brand`, `GlassStyle`, `colors.xml`, `studio_theme.xml`) without modifying any brand definition:

| Token | Value / Source | Role |
|---|---|---|
| `FLOATING_PANEL_BG` | Translucent `#111929` | Top pill toolbar, left vertical strip, Brush Studio container |
| `STUDIO_CARD_BG` | Translucent `#29233B` / `#173039` | Brush library cards, active layer highlight, modal cards |
| `LAGOON_WEDGE_IDLE` / `HOVER` | Orbital slate / violet glass | Radial marking menu wedge states |
| `PUCK_RING_ACTIVE` / `ACCENT_AMBER` | `#FFAD01` / `#FFC38A` | Active tool indicator, active puck scrub ring, active slider fill |
| `ACCENT_LAVENDER` / `ACCENT_TEAL` | `#C7A1FF` / `#88DFD0` | Secondary studio accents, Bezier curve handles, guide overlays |
| `TEXT_PRIMARY` / `TEXT_SECONDARY` | `#F4F1FA` / `#C7C4D5` | HUD typography & micro-labels |

---

## 3. Spatial HUD Components

### Corner Lagoon (`LagoonMenuView`)
- Quarter-circle radial widget anchored bottom-left (`Gravity.BOTTOM or Gravity.START`), mirrorable to bottom-right via `AppSettings.getLagoonMirrored` in Settings.
- Six 15° radial wedges:
  1. **File** — Tap: File/Canvas menu (New, Save copy, Export PNG/Video, Share); Flick: Save/Export.
  2. **Edit** — Tap: Edit/Transform menu (Undo, Redo, Transform/Select, Clear Layer); Flick: Undo.
  3. **Brush** — Tap: Brush & Color menu (Brush Library, Custom Brush Studio, Color Editor, Eyedropper); Flick: Custom Brush Studio.
  4. **Guides** — Tap: Guides & Assists menu (Straight Ruler, Ellipse, French Curve, Perspective Grid, Symmetry, Predictive Stroke); Flick: Cycle Symmetry.
  5. **View** — Tap: View/Navigation menu (Reset Infinite Zoom, Fit to Screen, Toggle Fullscreen UI); Flick: Reset Zoom.
  6. **UI** — Tap or Flick: One-tap hide/show all floating palettes while keeping the Lagoon visible.

### Floating Dual-Ring Brush Puck (`BrushPuckView`)
- **Horizontal drag / Outer ring:** Scrubs active brush size (`1..160 px`) and drives `ZoomableCanvasView.setPuckPreview(...)` to render a live concentric diameter preview circle at the center of the viewport.
- **Vertical drag / Inner ring:** Scrubs active brush opacity/flow (`5%..100%`) with a live percentage HUD readout.
- **Center tap:** Toggles between the active brush and its corresponding eraser (`BrushLibraryCatalog.correspondingEraserFor`), restoring the previous brush on the next tap.
- **Color Puck mode (top-left mode badge):** Exposes an outer Hue sweep ring and inner Saturation (horizontal) / Luminance (vertical) scrubbing.
- **Repositioning (top-right handle):** Drags the Puck anywhere on screen and persists `(puck_x, puck_y)` in `SharedPreferences("zoomart_panels")`.

### Left Floating Brush Palette (`LeftBrushPaletteView`)
- Vertical quick-slot strip (*Pencil*, *Copic*, *Paint*, *Smudge*, *Studio*) + expandable categorized **Brush Library Drawer** showing preset descriptions, glaze badges, and a direct `⚙` launch into **Custom Brush Studio**.
- Bottom pinned live **Quick-Color Swatch** and **Colorless Blender** (`∅`) toggle.

### Right Floating Layer Stack (`LayersPanel` + `LayerData`)
- Preserves all per-row controls while adding live miniature `LayerThumbView` previews, a header 11-mode `Blend: <Mode> ▾` dialog picker, a custom dark-glass `ActiveOpacityTrackView` header scrubber, and undoable **Alpha Lock** (`α Lock`) and **Clipping Mask** (`Clip`) toggles.
- All 11 `LayerBlend` entries (`NORMAL`, `MULTIPLY`, `SCREEN`, `OVERLAY`, `DARKEN`, `LIGHTEN`, `COLOR_DODGE`, `COLOR_BURN`, `SOFT_LIGHT`, `HARD_LIGHT`, `ADD_GLOW`) render in `ZoomableCanvasView` and persist cleanly via `DocumentCodec`.

---

## 4. Custom Brush Engine & Studio (`BrushPreset`, `BrushTextureCache`, `BrushStudioModal`)

- **Schema (`BrushPreset` / `BrushSpec`):** All new studio parameters on `BrushSpec` are additive and defaulted so legacy strokes remain fast-path compatible and compact in `DocumentCodec`. When `BrushSpec.usesStudioStampPipeline()` is true, `ZoomableCanvasView.drawStudioStampStroke` evaluates:
  - Per-point **Stylus Dynamics** (`widthForDynamics`, `alphaForDynamics`) using cubic Bezier `DynamicsCurve` plus `MotionEvent` `AXIS_TILT`, `AXIS_ORIENTATION`, and stroke velocity.
  - **Start/End Taper** and `tipSharpness`.
  - **Dual-Texture Grain** (`BrushTextureCache`): seamless 128×128 procedural grain tiles (`CANVAS`, `COLD_PRESS_WATERCOLOR`, `ROUGH_TOOTH`, `MARKER_BLEED`, `HALFTONE`) applied in world-space (scales with zoom) or screen-space (constant paper scale).
  - **Rotation jitter / follow-stroke tangent**, **scatter**, **HSB per-dab color jitter**, **wet mix / dilution / paint load**, and **Copic-style alpha-accumulation glaze mode**.
- **Built-in Catalog (`BrushLibraryCatalog`):** 25 Sketchbook-inspired presets across 4 categories plus persisted user `CUSTOM` presets stored as JSON via `AppSettings.getCustomBrushPresetsJson`.
- **Brush Studio Modal (`BrushStudioModal`):** 4 tabs (`Properties`, `Texture`, `Dynamics` with touch-draggable `DynamicsCurveView`, `Wet Mix`), an interactive `StudioScratchpadView` using the same dual-texture stamp renderer, and JSON Import/Export.

---

## 5. Precision Assists (`DrawingGuideState`, `PredictiveStrokeEngine`)

- **Interactive Guides (`DrawingGuideState`):** Screen-space geometric projection (`STRAIGHT_RULER`, `ELLIPSE_GUIDE`, `FRENCH_CURVE` with 3 curve profiles, `PERSPECTIVE_GRID` vanishing-point ray lock) applied before `Camera.screenToLocal` conversion so guided strokes remain crisp across infinite zoom levels.
- **Predictive Stroke (`PredictiveStrokeEngine`):** Levels 1–5 Laplacian live preview smoothing without mutating raw points, plus pen-up shape recognition (straight line, circle, ellipse, circular arc) at levels ≥ 2.
- **Flood Fill & Selection Modes:** Scanline tolerance flood fill (`Solid`, `Linear Gradient`, `Radial Gradient`) and `Marquee`, `Lasso`, and `Magic Wand` selection modes integrated in `ZoomableCanvasView` and `DrawingViewModel`.

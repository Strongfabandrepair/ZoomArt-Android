# Hybrid Studio & Custom Brush Engine Architecture

ZoomArt pairs its nested local-frame infinite-zoom canvas with a **Sketchbook Tablet + Sketchbook Pro hybrid UI** and a parametric **Custom Brush Studio**—built entirely in programmatic Kotlin Android Views and mapped onto ZoomArt's orbital dark-glass palette.

---

## 1. Visual Hierarchy & Gesture Isolation

```
Activity content FrameLayout (2 children — strict gesture isolation)
├── ZoomableCanvasView                  Full-bleed infinite-zoom scene renderer + touch/stylus/hover router
│     └── onDraw: drawScene (async 512×512 RetainedTileCache + fallback + direct path, 11 blend modes, alpha lock, clipping mask)
│               + drawHoverReticle + drawSelectionOverlay (marquee / lasso / magic wand)
│               + drawDrawingGuide (ruler / ellipse / French curve / perspective grid)
│               + drawSymmetryAxes (mirror / 4-way / radial 2..16 axes)
│               + drawLazyOverlay + drawPuckPreviewHud + drawZoomReadout
└── OverlayLayer (FrameLayout)          Non-clickable sibling above canvas; passes unconsumed touches through + reclamps on resize (13 children)
      ├── FloatingPanel "ToolbarDock"   Top-center customizable pill toolbar (Kind.DOCK: Undo, Redo, Select, Quick Tools, Layers, Delete, More)
      ├── FloatingPanel x 6             Draggable frosted-glass tool shells (Brush, Layers, Pins, Shapes, Blend, Image)
      ├── LeftBrushPaletteView          Customizable left-edge vertical quick-slot strip + viewport-adaptive Brush Library Drawer
      ├── BrushPuckView                 Draggable dual-ring Brush Puck / Color Puck overlay + customizable center action
      ├── LagoonMenuView                Bottom-left (or mirrored bottom-right) customizable 6-wedge radial marking menu + ExploreByTouchHelper
      ├── QuickToolsPopoverView         Anchored floating Recent/Frequent (`4..8`) & reorderable Pinned Favorites popover
      ├── BrushStudioModal              Centered tabbed Custom Brush Studio editor + live scratchpad (responsive sizing)
      └── HudCustomizeModal             Centered 4-surface HUD customization sheet (HUD/Modal/Hidden, reorder, Reset Tab / Reset All)
```

- **Gesture isolation:** `OverlayLayer` never consumes touches itself. `LagoonMenuView` returns `false` for touches outside its quarter-circle arc; `BrushPuckView` returns `false` outside its outer ring and corner tabs; `QuickToolsPopoverView`, `BrushStudioModal`, and `HudCustomizeModal` stay `View.GONE` until opened. Stylus strokes, hover reticle tracking, and multi-touch pinch-zoom/pan gestures on the canvas never conflict with HUD controls.
- **Fullscreen UI toggle:** `OverlayLayer.setAllPalettesHidden(hidden)` hides the top toolbar, open shells, left palette, and Brush Puck while keeping `LagoonMenuView` (`keepVisibleOnUiHide = true`) accessible in the corner.
- **Multi-window & recreation continuity:** `OverlayLayer.onSizeChanged()` / `reclampHudWidgets()` delegates to `FloatingPanel.reclampToParent()`, `BrushPuckView.clampToParent()`, `QuickToolsPopoverView`, and `LeftBrushPaletteView.adaptToViewport()` without mutating the 13-child hierarchy. `MainActivity.onSaveInstanceState` / `restoreUiState` (backed by `HudPreferencesStore`) preserves active tool, `BrushSpec`, eraser state, rotation, open panel, drawer category, Puck mode/offset, palette visibility, HUD customization, Quick Tools stats/favorites, and open modal state across split-screen resizing and rotation; `onMultiWindowModeChanged` cancels live gestures and reclamps HUD overlays.

---

## 2. Semantic Overlay Tokens (`StudioOverlayTokens`)

`app/src/main/java/com/example/zoomart/ui/glass/StudioOverlayTokens.kt` derives every hybrid HUD surface, border, wedge, and puck ring from ZoomArt's existing orbital brand tokens (`Brand`, `GlassStyle`, `colors.xml`, `studio_theme.xml`) without altering `colors.xml`, `studio_theme.xml`, or `Brand`. `GlassStyle` secondary text tokens (`TEXT_SECONDARY` `#B0B8C2`, `LIGHT_INK_SECONDARY` `#555555`) are tuned so primary and supporting labels meet WCAG AA >= 4.5:1 contrast across both dark-glass and pale Atelier surfaces:

| Token | Value / Source | Role |
|---|---|---|
| `FLOATING_PANEL_BG` | Translucent `#111929` | Top pill toolbar, left vertical strip, Brush Studio container |
| `STUDIO_CARD_BG` | Translucent `#29233B` / `#173039` | Brush library cards, active layer highlight, modal cards |
| `LAGOON_WEDGE_IDLE` / `HOVER` | Orbital slate / violet glass | Radial marking menu wedge states |
| `PUCK_RING_ACTIVE` / `ACCENT_AMBER` | `#FFAD01` / `#FFC38A` | Active tool indicator, active puck scrub ring, active slider fill |
| `ACCENT_LAVENDER` / `ACCENT_TEAL` | `#C7A1FF` / `#88DFD0` | Secondary studio accents, Bezier curve handles, guide overlays |
| `TEXT_PRIMARY` / `TEXT_SECONDARY` | `#ECEDEF` / `#B0B8C2` | WCAG AA accessible HUD typography & micro-labels |

---

## 3. Spatial HUD Components

### Corner Lagoon (`LagoonMenuView`)
- Quarter-circle radial widget anchored bottom-left (`Gravity.BOTTOM or Gravity.START`), mirrorable to bottom-right via `AppSettings.getLagoonMirrored` in Settings.
- Exposes all 6 wedges as virtual accessibility nodes via `LagoonExploreHelper` (`ExploreByTouchHelper`) with localized flick hints, bounds, and `ACTION_CLICK` / `ACTION_LONG_CLICK` support.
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
- **Center tap:** Customizable quick action via `HudCustomizeModal` / `HudPreferencesStore` (defaults to toggling between the active brush and its corresponding eraser via `BrushLibraryCatalog.correspondingEraserFor`, restoring the previous brush on the next tap).
- **Color Puck mode (top-left mode badge):** Exposes an outer Hue sweep ring and inner Saturation (horizontal) / Luminance (vertical) scrubbing.
- **Accessibility & repositioning (top-right handle):** Exposes `AccessibilityDelegateCompat` click and forward/backward scroll actions with dynamic state descriptions, drags anywhere on screen with `(puck_x, puck_y)` persistence in `SharedPreferences("zoomart_panels")`, and clamps within viewport bounds on split-screen or rotation (`clampToParent()` / `restorePuckState()`).

### Left Floating Brush Palette (`LeftBrushPaletteView`), Vertical Dock, Quick Tools & HUD Customization (`QuickToolsPopoverView`, `HudCustomizeModal`)
- Scrollable, customizable, and repositionable vertical quick-slot strip (top grip handle drags anywhere in the viewport, persists `(left_palette_x, left_palette_y)` in `SharedPreferences("zoomart_panels")`, clamps on resize/rotation, and flips the categorized **Brush Library Drawer** leftward when anchored on the right half) + viewport-adaptive drawer showing preset descriptions, glaze badges, and a direct `⚙` launch into **Custom Brush Studio** (all interactive controls enforce >= 48dp touch height). Can be shown/hidden or reordered via `HudCustomizeModal`.
- Optional vertical dock orientation (`AppSettings.getDockOrientation == 1`) wraps the **Hide/Show tools** toggle cleanly, sizes its scrollable pill card tightly to the active button count without trailing empty space, and rebuilds automatically on Settings return.
- Bottom pinned live **Quick-Color Swatch** and **Colorless Blender** (`∅`) toggle.
- Anchored **`QuickToolsPopoverView`** (launched from Top Pill **Quick Tools**) presents a dynamic `4..8` **Recent / Frequent** section with 24h decay alongside a reorderable **Pinned Favorites** shelf plus secondary **Edit / Brush Studio** and **Customize HUD** actions.
- **`HudCustomizeModal`** provides 4-surface customization (**Top Pill**, **Left Palette**, **Lagoon**, **Brush Puck**) with `HUD` / `Modal` / `Hidden` placement (and anti-lockout guards), drag + TalkBack Up/Down reordering, and **Reset Tab / Reset All** backed by `HudPreferencesStore`.

### Right Floating Layer Stack (`LayersPanel` + `LayerData`)
- Preserves all per-row controls while adding live miniature `LayerThumbView` previews, a header 11-mode `Blend: <Mode> ▾` dialog picker, a custom Switch Access/TalkBack-accessible dark-glass `ActiveOpacityTrackView` header scrubber, and undoable **Alpha Lock** (`α Lock`) and **Clipping Mask** (`Clip`) toggles.
- All 11 `LayerBlend` entries (`NORMAL`, `MULTIPLY`, `SCREEN`, `OVERLAY`, `DARKEN`, `LIGHTEN`, `COLOR_DODGE`, `COLOR_BURN`, `SOFT_LIGHT`, `HARD_LIGHT`, `ADD_GLOW`) render in `ZoomableCanvasView` and persist cleanly via `DocumentCodec`.

---

## 4. Custom Brush Engine & Studio (`BrushPreset`, `BrushTextureCache`, `RetainedTileCache`, `BrushStudioModal`)

- **Schema (`BrushPreset` / `BrushSpec`):** All new studio parameters on `BrushSpec` are additive and defaulted so legacy strokes remain fast-path compatible and compact in `DocumentCodec`. When `BrushSpec.usesStudioStampPipeline()` is true, `ZoomableCanvasView.drawStudioStampStroke` evaluates:
  - Per-point **Stylus Dynamics** (`widthForDynamics`, `alphaForDynamics`) using cubic Bezier `DynamicsCurve` plus `MotionEvent` `AXIS_TILT`, `AXIS_ORIENTATION`, and stroke velocity (also preserved across `StrokeTransforms` alongside S Pen hover reticle previews via `onHoverEvent`).
  - **Start/End Taper** and `tipSharpness`.
  - **Dual-Texture Grain (`BrushTextureCache`):** seamless 128×128 procedural grain tiles (`CANVAS`, `COLD_PRESS_WATERCOLOR`, `ROUGH_TOOTH`, `MARKER_BLEED`, `HALFTONE`) with synchronized bounded LRU caches for tinted grain `BitmapShader`s (`48`) and soft-dab `RadialGradient`s (`128`), applied in world-space (scales with zoom) or screen-space (constant paper scale).
  - **Dense Rendering (`RetainedTileCache` & `StrokeIndex`):** Scenes with `>= 250` visible committed strokes (or `>= 120` studio-pipeline strokes) use allocation-free `StrokeIndex.queryVisibleLevelSet` spatial queries paired with a memory-bounded `512×512` tile cache (`8–24 MiB`, capped at `14 MiB` on tighter heaps, evicting/trimming cleanly via `trimMemory`) that runs prioritized off-thread `ZoomArt-TileWorker` rasterization with epoch/bucket cancellation, immediate stale/adjacent-bucket/prior-digest fallback compositing, idle adjacent-bucket warmup, and automatic bypass when live glaze, non-normal layer blends, clipping masks, or alpha locks require exact per-pass compositing.
  - **Rotation jitter / follow-stroke tangent**, **scatter**, **HSB per-dab color jitter**, **wet mix / dilution / paint load**, and **Copic-style alpha-accumulation glaze mode**.
- **Built-in Catalog (`BrushLibraryCatalog`):** 25 Sketchbook-inspired presets across 4 categories plus persisted user `CUSTOM` presets stored as JSON via `AppSettings.getCustomBrushPresetsJson`.
- **Brush Studio Modal (`BrushStudioModal`):** 4 tabs (`Properties`, `Texture`, `Dynamics` with touch & click-accessible `DynamicsCurveView`, `Wet Mix`), an interactive `StudioScratchpadView` reusing `BrushTextureCache` gradients, responsive viewport resizing (`onSizeChanged`), `restoreState`, and JSON Import/Export.

---

## 5. Precision Assists (`DrawingGuideState`, `PredictiveStrokeEngine`)

- **Interactive Guides (`DrawingGuideState`):** Screen-space geometric projection (`STRAIGHT_RULER`, `ELLIPSE_GUIDE`, `FRENCH_CURVE` with 3 curve profiles, `PERSPECTIVE_GRID` vanishing-point ray lock) applied before `Camera.screenToLocal` conversion so guided strokes remain crisp across infinite zoom levels.
- **Predictive Stroke (`PredictiveStrokeEngine`):** Levels 1–5 Laplacian live preview smoothing without mutating raw points, plus pen-up shape recognition (straight line, circle, ellipse, circular arc) at levels ≥ 2.
- **Flood Fill & Selection Modes:** Scanline tolerance flood fill (`Solid`, `Linear Gradient`, `Radial Gradient`) and `Marquee`, `Lasso`, and `Magic Wand` selection modes integrated in `ZoomableCanvasView` and `DrawingViewModel`.

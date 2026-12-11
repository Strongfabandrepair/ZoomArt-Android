# Workspace tools, guides & drawing aids

## Spatial hybrid HUD (Lagoon, Brush Puck, Top Pill & Left Palette)

- **Top Floating Pill Toolbar:** Anchored top-center (`Gravity.TOP or Gravity.CENTER_HORIZONTAL`) inside `OverlayLayer` and condensed to prevent horizontal scrolling, keeping remembered **Hide/Show tools**, **Brush**, **Layers**, contextual **Delete** (in `SELECT` mode), and **More** (Drawing aids, Pick, Shapes, Blend, Lazy, Image, Pins, Import, Text, Clear, Zoom out/in, PNG, Video, Demo) while Undo/Redo, Selection, Transform, Fill, Guides, Symmetry, Predictive Stroke, and Brush Studio live on the Lagoon and Left Brush Palette.
- **Corner Lagoon (`LagoonMenuView`):** Bottom-left (or mirrored bottom-right via Settings) 6-wedge radial marking menu supporting tap submenus, press-drag-release flick shortcuts, `ExploreByTouchHelper` accessibility actions, outside-arc canvas passthrough, and one-tap fullscreen palette hiding that keeps the Lagoon anchor visible.
- **Floating Dual-Ring Brush Puck (`BrushPuckView`):** Draggable overlay scrubbing Size (horizontal drag + center-viewport concentric preview), Opacity/Flow (vertical drag + `%` HUD readout), Brush ↔ Eraser (center tap), and Hue / Saturation / Luminance in Color Puck mode, with persisted screen position and split-screen clamping.
- **Left Floating Brush Palette (`LeftBrushPaletteView`):** Scrollable vertical quick-slot strip + viewport-adaptive categorized Brush Library Drawer + bottom-pinned live Color Swatch & Colorless Blender toggle.

## Interactive drawing guides (`DrawingGuideState`)

Accessible from the top pill toolbar or Lagoon **Guides** wedge:

- **Straight Ruler:** Projects strokes onto a rotatable straight line through the guide's draggable center handle.
- **Ellipse Guide:** Projects strokes onto a rotatable/resizable ellipse `(centerX, centerY, radiusX, radiusY, angleDeg)`.
- **French Curve:** Projects strokes onto 3 selectable cubic Bezier scroll/arch/S-curve profiles.
- **Perspective Grid:** Displays a horizon line with left/right vanishing points and snaps each stroke at pen-down to vertical or the nearest vanishing-point ray.

Guide projection runs in screen space prior to `Camera.screenToLocal` conversion, so guided strokes remain vector-crisp at any infinite-zoom depth. Guides are rendered only as canvas overlays and never appear in PNG or MP4 exports.

## Predictive Stroke (`PredictiveStrokeEngine`)

Selectable from **Off (0)** through **Levels 1–5**:

- Live drawing applies non-destructive multi-pass Laplacian smoothing for preview rendering without mutating raw recorded samples.
- On pen-up (levels ≥ 2), analyzes stroke geometry in level-local coordinates to recognize and snap **straight lines**, **circles**, **ellipses**, and (levels ≥ 3) **circular arcs** within level-scaled tolerances.

## Dynamic symmetry (`DrawingViewModel.Symmetry`)

Offers **Off**, **Vertical**, **Horizontal**, **4-Way**, and **Radial (2–16 axes)**:

- Axes center on the current viewport, rotate with canvas orientation, and lock for the duration of each stroke.
- Live symmetry copies render during drawing and commit as a single atomic document command, so one **Undo** / **Redo** covers all mirrored or radially rotated strokes (up to 16 copies). Exact duplicate axis points are suppressed; cancelled or locked-layer strokes never commit partial groups.
- Copies persist as normal strokes with `stampFlipX`/`stampFlipY` and rotated nib angles across saves, `.zoomart` archives, and exports.

## Flood fill & selection modes

- **Flood Fill (`Tool.FILL`):** Supports **Solid**, **Linear Gradient**, and **Radial Gradient** modes with a configurable color **Tolerance** (`0..255`).
- **Selection (`DrawingViewModel.SelectionMode`):** Supports **Marquee**, **Lasso** (freehand polygon), and **Magic Wand** (tolerance region) alongside Move, Resize, Rotate, Flip, and Delete transforms.

## Stabilization

`LazyBrush` offers **ROPE**, **WEIGHTED**, and **FINISH** stabilization alongside **Streamline** per-brush stabilization in Custom Brush Studio. Workspace method, enabled state, and radius persist across restarts.

## Studio gallery, durable saves & resumable archive jobs

- `ProjectLibraryActivity` filters by name, loads at most 24 cards per page with 112×84 dp cached previews (`ProjectThumbnails`, up to 64 atomic PNG cache entries) and timestamps, and displays a live progress/retry/cancel status card for `.zoomart` archive jobs managed by `ArchiveJobManager` and `ArchiveJobService` (`BIND_JOB_SERVICE`).
- **Clean unused** runs a conservative orphan-asset sweep against all active sessions, checkpoints, recovery backups, and trashed entries before pruning unreferenced `imports/` bitmaps.
- Working sessions pair CoW `SessionWriter` atomic checkpoints with incremental CRC32 write-ahead journaling (`SessionJournal`) so committed strokes/shapes/smudges recover cleanly after unexpected process termination.
- PNG export renders a 512 px **Export preview** before saving; completed PNGs show a 384 px thumbnail and completed MP4 tours attempt to decode a poster frame. Editing guides and live strokes are always excluded.

## Verification & limits

- **309 local unit & Robolectric tests across 40 suites**, `lintDebug`, `lintRelease`, `assembleDebug`, `assembleDebugAndroidTest`, `assembleRelease`, and `bundleRelease` pass with zero failures or lint errors (plus `-PrequireReleaseSigning=true` guard verification). Coverage spans `HybridStudioTest`, `GlassPanelTest`, `DurabilityFaultInjectionTest`, `ArchiveJobTest`, `DenseRenderingPerformanceTest`, `AccessibilityAndLocalizationTest`, and `MultiWindowPhoneMatrixTest`.
- GitHub Actions CI run [48813286156](https://github.com/Strongfabandrepair/ZoomArt-Android/actions/runs/48813286156) (`verify`, `device-smoke (26)`, `device-smoke (36)`) and two USB Samsung tablet `connectedDebugAndroidTest` runs passed (`10,000`-stroke steady-state pan/zoom improved to `6.46–8.88 ms` p50). Manual S Pen/phone checks, upload-key provisioning, and Play internal-track testing remain in [Release hardening](RELEASE_HARDENING.md).

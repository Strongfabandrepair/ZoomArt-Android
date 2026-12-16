# Workspace tools, guides & drawing aids

## Spatial hybrid HUD (Lagoon, Brush Puck, Top Pill & Left Palette)

- **Top Floating Pill / Vertical Dock, Active Mode Badge & Quick Tools Popover:** Anchored top-center (`Gravity.TOP or Gravity.CENTER_HORIZONTAL`, or `Gravity.END or Gravity.CENTER_VERTICAL` in optional vertical dock mode with wrapped **Hide/Show tools** toggle and content-hugging height) inside `OverlayLayer` in a non-clipping responsive scroll strip defaulting to **Undo**, **Redo**, **Select**, **Quick Tools**, **Layers**, contextual **Delete** (in `SELECT` mode), and **More** (Drawing aids, Pick, Shapes, Blend, Lazy, Image, Pins, Import, Text, Clear, Zoom out/in, PNG, Video, Demo). Active tool chips show an amber fill/accent border (`StudioOverlayTokens`), and a persistent **Active Mode** badge above the zoom readout surfaces the current tool and sub-mode even when panels or docks are collapsed; hover reticles are suppressed across all HUD controls so the S Pen reticle renders strictly over exposed canvas (`OverlayLayer.containsHudAt`). Every `FloatingPanel` (`Kind.PANEL`) exposes a shared `48×48dp` upper-end **✕** close button (plus Back/`Esc` parity and full touch consumption to avoid canvas bleed-through), while `ShapesPanel`, `BlendPanel`, `BrushStudioModal`, `HudCustomizeModal`, `ColorPickerDialog`, and tool dialogs expose explicit **Cancel** rollbacks. Tapping **Quick Tools** opens `QuickToolsPopoverView` with a dynamic `4..8` **Recent / Frequent** shelf (24h decay), drag/Up-Down reorderable **Pinned Favorites**, and secondary access to Brush Studio and **Customize HUD**.
- **Full 4-Surface HUD Customization (`HudCustomizeModal` & `HudPreferencesStore`):** Top Pill, Left Brush Palette, Lagoon wedges, and Brush Puck quick actions support persisted `HUD` / `Modal` / `Hidden` placement (with anti-lockout guards), drag + TalkBack move-up/down reordering, Left Palette visibility toggle, and Reset Tab / Reset All.
- **Corner Lagoon (`LagoonMenuView`):** Bottom-left (or mirrored bottom-right via Settings) customizable 6-wedge radial marking menu supporting tap submenus, press-drag-release flick shortcuts, `ExploreByTouchHelper` accessibility actions, outside-arc canvas passthrough, and one-tap fullscreen palette hiding that keeps the Lagoon anchor visible.
- **Floating Dual-Ring Brush Puck (`BrushPuckView`):** Draggable overlay scrubbing Size (horizontal drag + center-viewport concentric preview), Opacity/Flow (vertical drag + `%` HUD readout), customizable center tap action (default Brush ↔ Eraser), and Hue / Saturation / Luminance in Color Puck mode, with persisted screen position and split-screen clamping.
- **Left Floating Brush Palette (`LeftBrushPaletteView` & `ToolbarVisibilityState`):** Draggable via its top grip handle anywhere in the window (persisted position, viewport clamping, and automatic leftward drawer flip when placed on the right half), scrollable customizable vertical quick-slot strip with synchronized `9–10sp` `TextViewCompat` uniform label autosizing on compact phone widths (`< 520dp` / `< 600dp` smallest width, tablet `9.5sp` unchanged) + viewport-adaptive categorized Brush Library Drawer (with synchronized **Mask | Slice** eraser mode toggle) + bottom-pinned live Color Swatch & Colorless Blender toggle. A `48×48dp` **‹** collapse button hides ONLY the left rail (persisted via `left_toolbar_hidden`, independent of global `Hide tools`, also toggleable from **More**) and surfaces a `<= 48dp` tall **›** restore tab with Android `systemGestureExclusionRects` and automatic `OverlayLayer.dockBounds` collision avoidance, reclaiming full canvas hit-area underneath (`OverlayLayer.containsHudAt`).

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
- On pen-up (levels ≥ 2), analyzes stroke geometry in level-local coordinates to recognize and snap **straight lines**, **circles**, **ellipses**, **triangles**, **rectangles/squares**, **polygons**, **5-point stars** (outline and 1-stroke pentagrams), and (levels ≥ 3) **circular arcs** with sharp-corner/star preservation up through Level 5 while letting freehand scribbles remain `FREEHAND`.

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
- Working sessions pair CoW `SessionWriter` atomic checkpoints with incremental CRC32 write-ahead journaling (`SessionJournal`) so committed strokes/shapes/smudges recover cleanly after unexpected process termination. Once a drawing is manually saved for the first time (via **Studio → Save copy** or Lagoon **File → Save Session** / flick) or opened from **Your studio**, subsequent 15s autosaves and pause saves also update that linked project location (`active_project_path`) alongside `zoomart_session.json`; **Start New** or deleting/trashing the project clears the link.
- PNG export renders a 512 px **Export preview** before saving; completed PNGs show a 384 px thumbnail and completed MP4 tours attempt to decode a poster frame. Editing guides and live strokes are always excluded.

## Verification & limits

- **`375` local unit & Robolectric tests**, `lintDebug` (0 errors), `lintRelease` (0 errors), `assembleDebug`, `assembleDebugAndroidTest`, and signed `assembleRelease` (`-PrequireReleaseSigning=true`) pass with zero failures or lint errors. Coverage spans `QaChecklistRegressionTest`, `HudCustomizationAndQuickToolsTest`, `ZoomPipelineHardeningTest`, `HybridStudioTest`, `GlassPanelTest`, `AutoHideStateTest`, `EraserTest`, `RenderingRegressionTest`, `CameraLevelTest`, `StrokeIndexTest`, `DocumentCodecTest`, `LayerUndoTest`, `P2LayersTest`, `P3ShapesTest`, `P4ImageUiTest`, `CompactLayoutTest`, `WorkspaceFeaturesTest`, `DurabilityFaultInjectionTest`, `ArchiveJobTest`, `DenseRenderingPerformanceTest`, `AccessibilityAndLocalizationTest`, `ReleaseIntegrityTest`, and `MultiWindowPhoneMatrixTest`.
- Physical USB dual-device instrumentation (`DrawingFrameProfileTest` + `RenderParityInstrumentedTest`) and signed release verification on Samsung Galaxy Tab S9 FE and Samsung Galaxy Note 8 are recorded in [Release hardening](RELEASE_HARDENING.md) and the [Dual-Device S Pen QA Checklist](qa/s_pen_dual_device_checklist.md).

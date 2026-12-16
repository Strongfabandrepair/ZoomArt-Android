# ZoomArt user guide

For the current **0.7.0 development build**. Requires Android 8.0 or later. A pressure-sensitive stylus such as an S Pen is recommended; finger drawing can be enabled in Settings. Hovering an S Pen shows a live brush-size cursor reticle strictly over the open drawing canvas (never over floating HUD panels or toolbars), while an **Active Mode** badge in the HUD always shows the current tool and sub-mode.

Open **User Guide** on the title screen to read these instructions offline in **English**, **Spanish**, **French**, or **Arabic**. Use **Topics** to jump to a section and **Back** to return to the welcome screen.

## Your first drawing

1. Open **ZoomArt**. Choose **Start New** on the welcome screen. If a session already exists, confirm only after reading the backup message.
2. Tap **Quick Tools** on the top pill to pick from dynamically ranked **Recent & Frequent** brushes or your **Pinned Favorites**, or use categories on the **Left Brush Palette** (**Pencil**, **Copic**, **Paint**, **Smudge**, **Studio**) to explore all 25 presets.
3. Draw with your stylus. Use one finger to pan and two fingers to pinch/zoom (or two fingers to navigate if finger drawing is enabled).
4. Drag the floating **Brush Puck** horizontally to scrub brush size or vertically to scrub opacity, or tap its center core to run its configurable quick action (Eraser toggle by default).
5. Open **Studio → Save copy** (or flick the **File** wedge on the corner **Lagoon**) to save a named checkpoint. For a backup outside the app, export that checkpoint as a portable `.zoomart` archive.

**Resume Project** opens the working session. **Your Studio** opens saved checkpoints. **Settings** controls drawing, Lagoon orientation, Brush Puck visibility, navigation, and **Customize Toolbars & HUD**. The impasto obsidian backdrop and subtle stardust motion are decorative; they are not added to your drawing or exports.

## Hybrid workspace: Top Pill, Quick Tools and HUD customization

ZoomArt combines a Sketchbook Tablet floating layout with Sketchbook Pro desktop tactile controls on top of its deep teal-enamel and burnished-brass theme:

- **Top floating pill toolbar & Active Mode indicator (customizable):** Centered at the top of the canvas with **Hide/Show tools**, **Quick Tools**, **Undo**, **Redo**, **Select**, **Layers**, contextual **Delete** (visible in Selection mode), and **More** (**Drawing aids**, **Pick**, **Shapes**, **Blend**, **Lazy**, **Image**, **Pins**, **Import**, **Text**, **Clear**, **Zoom out/in**, **PNG**, **Video**, **Demo**, **Customize**, **Settings**). Selected tools illuminate with a warm copper-amber glow and brushed-gold rim, and a persistent **Active Mode** pill (above the zoom capsule) keeps your current mode (such as **Brush**, **Shape · Star**, or **Select · Lasso**) visible even when panels or docks are collapsed. On compact phone or split-screen widths, the pill scrolls smoothly horizontally within the viewport bounds without clipping buttons.
- **Quick Tools & Favorites Popover:** Tap **Quick Tools** on the top pill (or the Brush Puck's quick badge) to open the floating Quick Tools card:
  - **Pinned Favorites:** Star (`☆` / `★`) any brush to pin it to the top shelf, long-press `≡` to drag-reorder or use the accessible `↑` / `↓` buttons, and tap any favorite to activate it immediately.
  - **Recent & Frequent:** Ranks brushes dynamically using persisted usage frequency with recency decay, with a `−` / `+` stepper letting you display **4 to 8** recent tools.
  - **Edit / Brush Studio & HUD Customize:** Use the card footer **Edit / Brush Studio** button to open the full Custom Brush Studio on demand, or tap the gear button in the header to customize toolbars.
- **Full Toolbar & HUD Customization Sheet:** Open **Settings → Customize Toolbars & HUD**, **More → Customize**, the Quick Tools gear button, or long-press the top pill toggle or left palette:
  - Customize **Top Pill**, **Left Palette**, **Lagoon**, and **Brush Puck** independently.
  - Place any control in the **HUD** surface, tuck it into the **Modal** overflow (`More` menu), or set it to **Hidden** (anti-lockout rules always keep `More` and HUD recovery accessible).
  - Reorder items via drag-and-drop (`≡`) or accessible `↑` / `↓` buttons, choose the **Center Tap Action** on the Brush Puck (*Eraser Toggle*, *Undo*, *Redo*, *Quick Tools*, *Color Picker*, *Colorless Blender*), toggle Left Palette visibility, and use **Reset Tab** or **Reset All** anytime.
- **Corner Lagoon (bottom-left by default):** A quarter-circle 6-wedge radial marking menu supporting both tap-to-open submenus and press-drag-release outward flick gestures:
  1. **File:** Tap for New, Save copy, Export PNG/Video, Share; flick to save/export.
  2. **Edit:** Tap for Undo, Redo, Transform/Select, Clear layer; flick to Undo.
  3. **Brush:** Tap for Brush Library, Custom Brush Studio, Color Editor, Eyedropper; flick to open Custom Brush Studio.
  4. **Guides:** Tap for Straight Ruler, Ellipse Guide, French Curve, Perspective Grid, Symmetry, Predictive Stroke; flick to cycle Symmetry.
  5. **View:** Tap for Reset Infinite Zoom, Fit to Screen, Fullscreen UI; flick to reset zoom.
  6. **UI:** Tap or flick to hide/show all floating palettes while keeping the Lagoon anchor accessible in the corner.
  Left-handed artists can mirror the Lagoon to the bottom-right corner in **Settings**. Touches outside the quarter-circle arc pass directly through to the canvas.
- **Floating Dual-Ring Brush Puck & Color Puck:**
  - Drag horizontally (or scrub the outer ring) to adjust **Brush Size** with a live concentric preview circle at the center of the canvas.
  - Drag vertically (or scrub the inner ring) to adjust **Opacity / Flow** with a live percentage HUD readout.
  - Tap the center core to trigger your chosen **Center Tap Action** (Brush ↔ Eraser toggle by default).
  - Tap the top-left badge on the Puck to switch into **Color Puck** mode: scrub the outer ring for **Hue**, and drag horizontally/vertically inside for **Saturation** and **Luminance**.
  - Drag the top-right handle on the Puck to reposition it anywhere on screen; its position is remembered across sessions. You can also hide or show the Brush Puck in **Settings**.
- **Left Floating Brush Palette:** Vertical strip on the left edge (drag its top grip handle to reposition anywhere in the window, with persisted coordinates and automatic drawer flip) featuring customizable quick slots (**Pencil, Copic, Paint, Smudge, Studio**), compact-phone uniform text autosizing so labels remain readable without truncation, an expandable categorized **Brush Library Drawer**, a direct gear button to edit any preset in **Custom Brush Studio**, a bottom-pinned live **Color Swatch** plus **Colorless Blender** toggle, and a compact **‹** header toggle to collapse ONLY the left rail independently from **Hide tools** (leaving a small dock-avoiding **›** tab or **More → Show Brush Rail** control to restore it while reclaiming canvas space).

By default, floating panels close immediately on stylus contact and stay closed until reopened, while the dock and HUD widgets auto-hide during active strokes and restore when you pause. Automatic hiding can be toggled in **Settings**. Every floating panel (**Brush**, **Layers**, **Pins**, **Shapes**, **Blend**, **Image**), modal (**Custom Brush Studio**, **Customize Toolbars & HUD**), popover (**Quick Tools**, **Brush Drawer**), and secondary picker/confirmation dialog also exposes an explicit **✕** close button or **Cancel** button (plus system **Back** / **Esc**) that dismisses without committing accidental changes or painting stray marks onto the canvas underneath.

## Navigate and draw

| Input | Default behavior |
|---|---|
| Stylus drag | Use the active drawing/editing tool; pressure, tilt, azimuth and velocity drive brush dynamics. |
| Stylus hover | Shows a size-accurate brush or eraser reticle ring over the exposed canvas only; moving onto the top pill, left toolbar, Lagoon, Puck, or floating panels hides the reticle cleanly (supported hardware such as S Pen). |
| Eraser-type stylus input | Erase, if the hardware supplies that input type. |
| One finger | Pan the canvas. |
| Two fingers | Navigate with pinch/zoom and canvas rotation; selection transforms use pinch/rotate when a selection is active. |
| Stylus long-press hold | Drop a bookmark pin at the current location and zoom depth. |
| Finger drawing enabled | A single finger draws; two fingers navigate. |

ZoomArt stores drawn geometry in nested local coordinate frames (`LevelTree` / `Camera`) using iterative traversals and asynchronous `512×512` `RetainedTileCache` rasterization. When zooming rapidly across quantized scale buckets, cached parent or adjacent-bucket fallback tiles composite immediately while high-resolution tiles rasterize in the background, and adjacent buckets pre-warm during idle pauses. At extreme magnification, the bottom-right readout switches cleanly to scientific notation. Non-destructive safety notices warn as you approach or reach the document limits (4,096 zoom levels, depth 512, 200,000 objects, 1,000,000 sampled points). Imported photographs retain their original pixel resolution.

## Custom Brush Studio and Brush Library

Open any category in the **Left Brush Palette** to choose from **25 built-in Sketchbook-inspired brushes**, or tap **Quick Tools** on the top pill for one-tap access to your Recent/Frequent and Pinned Favorite preset shortcuts:

| Category | Built-in presets |
|---|---|
| Primary / Pencils | Technical Pencil, HB Pencil, 2B Pencil, Charcoal, Pastel, Fountain Pen, Ballpoint Pen, Inking Pen |
| Markers | Chisel Tip Marker, Fine Tip Marker, Brush Marker, Copic Blending Marker (alpha-accumulation glaze mode) |
| Airbrushes & Paint | Soft Airbrush, Hard Airbrush, Watercolor Wash, Wet Oil Brush, Acrylic Flat, Gouache, Palette Knife |
| Smudge, Blur & Erasers | Smear, Blend, Blur, Sharpen, Hard Eraser, Soft Kneaded Eraser |

Tap **Studio** (from Quick Tools **Edit / Brush Studio**, the Left Brush Palette, or the preset gear icon) to launch the **Custom Brush Studio** modal:

- **Properties tab:** Size, Opacity, Flow, Hardness, Roundness, Stamp Spacing, Scatter, Streamline stabilization, Rotation Jitter, Follow-Stroke Direction, Start/End Taper, and Tip Sharpness.
- **Texture tab:** Dual-texture grain selector (**None, Canvas, Cold Press Watercolor, Rough Tooth, Marker Bleed, Halftone**) with Grain Scale, Depth, Contrast, and World-Space vs. Screen-Space texture scaling.
- **Dynamics tab:** Interactive touch-draggable cubic Bezier response curves for **Pressure → Size** and **Pressure → Opacity** (with Linear, Soft Touch, Firm Press, and S-Curve presets) plus **Tilt → Size**, **Tilt → Opacity**, **Velocity → Size**, and **Velocity → Scatter**.
- **Wet Mix tab:** Paint Load, Wet Mix/Pull, Dilution, Copic-style **Glaze Mode**, and per-dab **Hue, Saturation, and Brightness Jitter**.
- **Live Scratchpad & JSON Presets:** Test strokes immediately inside the modal scratchpad before tapping **Save Brush**, **Duplicate**, **Reset to Default**, or **Import/Export JSON**. Custom presets are stored under the **Custom Brushes** category and persist on device.

The classic **Brush Atelier** panel (with **Ink Lab** and **Replay**) also remains available under **More → Brush**.

## Guides, symmetry, predictive stroke and flood fill

- **Drawing Guides:** Choose **Straight Ruler, Ellipse Guide, French Curve** (with 3 curve profiles), or **Perspective Grid** from the Lagoon **Tools/Guides** wedge (**Guides** menu). Drag the guide's center handle to reposition or rotate it; strokes project cleanly onto the active guide while preserving infinite-zoom vector coordinates.
- **Dynamic Symmetry:** Offers **Off, Vertical, Horizontal, 4-Way**, and **Radial Symmetry (2 to 16 axes)** (from Lagoon **Tools/Guides** or **More → Drawing aids**). Axes center on the view, display live symmetry copies as you draw, and commit as a single atomic Undo/Redo step. Guides never appear in exports.
- **Predictive Stroke (Levels 1–5):** Level 0 uses direct input. Levels 1–5 apply progressive non-destructive curve smoothing during live preview; levels 2–5 also detect and snap straight lines, circles, ellipses, circular arcs, triangles, rectangles/squares, polygons, and 5-point stars when you lift the stylus while preserving crisp corners and star points at Level 5.
- **Stabilization:** **Rope**, **Weighted**, and **Finish** smoothing modes remain available alongside **Streamline** in Custom Brush Studio and **More → Drawing aids**.
- **Flood Fill:** Choose **Solid**, **Linear Gradient**, or **Radial Gradient** fill with an adjustable **Tolerance** slider from the Lagoon **Tools/Guides** wedge (**Guides → Fill**). Tap a closed region (or drag for gradient direction) to fill the active layer.

## Color, erasing and undo

Tap the pinned **Color Swatch** on the Left Brush Palette, the **Color** menu option, or switch the Brush Puck to **Color Puck** mode to pick colors. Use **Colorless Blender** on the left palette for unpigmented wet blending. **More → Pick** arms the eyedropper to sample any color from the canvas.

**Erase** (or tapping the center of the Brush Puck by default) switches to erasing. Choose between two persisted eraser modes in the **Smudge & Erase** drawer or **Brush** panel: **Mask** (default, layer-scoped `DST_OUT` pixel masking supporting hard or soft tips, zero geometry shift, and painting back over erased areas without cutting lower layers) or **Slice** (fixed analytic vector cutting preserving line weight and dynamics). The bottom-right pill displays `Eraser · Mask` or `Eraser · Slice` (or the active eraser brush + mode). **Undo** and **Redo** live directly on the top pill and restore completed gestures while preserving stylus tilt, azimuth, and velocity across selection transforms. Locked layers reject edits.

Undo history is an editing aid, not a backup across restarts. Use named checkpoints and exported `.zoomart` archives for versions you want to keep.

## Layers and selections

Tap **Layers** on the top pill to open the floating **Layer Stack**:

- **Header controls:** Active-layer **Blend Mode** picker exposing all **11 Blend Modes** (**Normal, Multiply, Screen, Overlay, Darken, Lighten, Color Dodge, Color Burn, Soft Light, Hard Light, Add/Glow**), a sleek active-layer **Opacity** track, and a collapse chevron.
- **Per-layer cards:** Live miniature layer thumbnail, active radio toggle, tappable name to rename, visibility checkbox, **Lock/Unlock**, **α Lock** (Alpha Lock — constrains new strokes to existing layer opacity), **Clip** (Clipping Mask — clips to the layer directly below), **Dup**, quick blend cycle, **Up/Dn** or long-press drag reorder, delete (**X**), and per-layer opacity slider.
- **+ Add layer** inserts a new sheet above the active layer. Layers and zoom levels are independent: one layer can hold details across many zoom levels.

Tap **Select** on the top pill to activate selection gestures (long-press or open Lagoon **Edit** to switch between **Marquee**, **Lasso**, and **Magic Wand** modes). Drag inside a selection to move it, drag handles or use two-finger pinch/rotate to transform it, and use the contextual **Delete**, **Flip**, and **Rotate** actions. Locked content is protected.

## Shapes, images, text, pins and tours

- **Shapes & Blend:** **More → Shapes** opens the Shapes panel to draw lines, rectangles, rounded rectangles, ellipses, triangles, polygons, 5-point stars, and arrows with live preview, explicit **Done**, **Cancel**, and header **✕** buttons (**Cancel**, **✕**, and **Back** revert uncommitted edits/previews and restore the previous tool cleanly), and updates the persistent **Active Mode** badge; **More → Blend** adjusts smudge strength/size/softness with explicit **Done**, **Cancel**, and **✕** controls (canceling restores prior smudge settings and tool).
- **Add Image / Text:** Import photos onto a new layer (with opacity, lock, display filters, and **Trace** mode) or place vector-crisp text overlays onto the active layer.
- **Pins and Video Tours:** Long-press with the stylus to place a bookmark pin at the current location and zoom depth. Open **More → Pins** to fly between bookmarks across hundreds of levels, or **More → Video** to export an MP4 camera tour.

## Save, reopen and back up

ZoomArt maintains a working session using incremental crash-safe journaling (`SessionJournal`) alongside the autosave interval selected in Settings and saving when the activity pauses. Atomic background commits keep your previous good save safe if an unexpected interruption occurs, though local autosave is still not a replacement for an external `.zoomart` backup.

After your first manual save (**Studio → Save copy** or Lagoon **File → Save Session** / flick) or after opening a saved drawing from **Your Studio**, subsequent 15s autosaves and pause saves continue updating that same saved project file alongside your working session so nothing gets lost. Choosing **Start New** unlinks the previous project so it stays intact, and **Studio → Save copy** lets you create an additional named snapshot anytime.

The studio shows artwork thumbnails and modification dates. **Search projects** filters by name. Larger libraries use **Previous** and **Next** pages of up to 24 cards. Thumbnails fit the saved visible artwork on a white background and are cached locally. Recovery and trashed projects also receive previews.

Tap a checkpoint card to choose:

| Action | What it does |
|---|---|
| Open drawing | Open the saved snapshot as the current working session. |
| Rename | Change the checkpoint's name. |
| Duplicate | Create another saved copy. |
| Export portable archive | Queue a background `.zoomart` export containing the document and referenced images. |
| Trash | Move the checkpoint into recoverable local trash after confirmation. |

Portable `.zoomart` archive imports and exports run via a resumable background queue with live progress, **Retry**, **Cancel**, and **Dismiss** controls in **Your Studio**. Use **Clean unused** in **Your Studio** to safely reclaim unreferenced imported image files that are no longer used by your active session, checkpoints, recovery backups, or Trash.

Use **Trash** at the top of the library to restore trashed projects. To move a drawing to another device, export a portable `.zoomart` archive and use **Studio → Import** on the destination device. Uninstalling the app or clearing app data removes local sessions, checkpoints, trash, and device-local custom brush presets.

## Export pictures and video

**More → PNG** (or Lagoon **File → Export PNG**) opens an **Export preview** for **Current view** or **Entire drawing**. Verify framing and tap **Save image**, or Cancel without creating a file. Exports always run deterministic synchronous tile compositing without editing guides or live strokes.

**More → Video** creates an MP4 zoom tour using bookmark views and shows a poster frame when available. For editable transfers, export a portable `.zoomart` project archive instead.

## Settings, motion and troubleshooting

Settings includes default brush, automatic panel hiding, finger drawing, autosave interval, dock orientation, **Mirror Lagoon to bottom-right (left-handed)**, **Show floating Brush Puck**, and **Customize Toolbars & HUD**. Android's animation setting (Reduce Motion) and Battery Saver freeze ambient backdrop particles and snap HUD spring transitions instantaneously without affecting your drawing.

ZoomArt supports **English**, **Spanish**, **French**, and **Arabic (RTL)** layouts (including this offline User Guide), adapts HUD panels and drawers when resizing across split-screen or portrait/landscape transitions, responds cleanly to Android memory-trim signals, and provides TalkBack and Switch Access support across the top pill, Quick Tools popover, HUD customization sheet, corner Lagoon, floating Brush Puck, Dynamics curves, and Layer opacity scrubber.

| Symptom | Check |
|---|---|
| My finger moves the view instead of drawing | Enable finger drawing in Settings, or use a stylus. |
| Ink does not appear | Active layer visibility, Lock, Alpha Lock, Clipping Mask, brush opacity, active tool, or active Guide constraint. |
| Floating palettes are hidden | Tap the corner Lagoon **UI** wedge (or **Show tools**) to restore all palettes, or reset via **Settings → Customize Toolbars & HUD**. |
| A tool disappeared from the top pill or HUD | Open **Customize Toolbars & HUD** (from **More → Customize**, Quick Tools gear, or **Settings**) to move items back to HUD or tap **Reset All**. |
| The brush feels delayed | Reduce **Streamline** in Brush Studio, lower **Predictive Stroke** level, or reduce **Stabilizer** radius. |
| A saved drawing seems unchanged | After your first manual save or opening a project from Your Studio, autosave updates that linked project; use **Save copy** to create a separate branch snapshot. |
| An image looks pixelated | Imported images have finite pixel resolution. |
| Deep-zoom or heavy scene slows down | Asynchronous tile rasterization warms adjacent scale buckets in the background while compositing fallback tiles immediately; save a checkpoint if approaching the 200k-object / depth-512 safety ceiling. |

See [release readiness](RELEASE_HARDENING.md) for verified test counts, async zoom-tiling benchmarks, and release engineering notes.

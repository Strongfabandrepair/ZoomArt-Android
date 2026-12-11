# ZoomArt user guide

For the current **0.7.0 development build**. Requires Android 8.0 or later. A pressure-sensitive stylus such as an S Pen is recommended; finger drawing can be enabled in Settings.

Open **User Guide** on the title screen to read these instructions offline. Use **Topics** to jump to a section and **Back** to return to the welcome screen.

## Your first drawing

1. Open **ZoomArt**. Choose **Start New** on the welcome screen. If a session already exists, confirm only after reading the backup message.
2. Tap a brush category on the **Left Brush Palette** (Pencil, Copic, Paint, Smudge, or Studio) to pick from 25 Sketchbook-style presets, or tap **Studio** to open **Custom Brush Studio** and test strokes on its live scratchpad.
3. Draw with your stylus. Use one finger to pan and two fingers to pinch/zoom (or two fingers to navigate if finger drawing is enabled).
4. Drag the floating **Brush Puck** horizontally to scrub brush size or vertically to scrub opacity, or tap its center to toggle between your brush and its matching eraser.
5. Open **Studio → Save copy** (or flick the **File** wedge on the corner **Lagoon**) to save a named checkpoint. For a backup outside the app, export that checkpoint as a portable `.zoomart` archive.

**Resume Project** opens the working session. **Your studio** opens saved checkpoints. **Settings** controls drawing, Lagoon orientation, Brush Puck visibility, and navigation preferences. The animated orbital background is decorative; it is not added to your drawing or exports.

## Hybrid workspace: Lagoon, Brush Puck and top toolbar

ZoomArt combines a Sketchbook Tablet floating layout with Sketchbook Pro desktop tactile controls on top of its orbital dark-glass theme:

- **Top floating pill toolbar:** Centered at the top of the canvas with **Hide/Show tools**, **Brush**, **Layers**, contextual **Delete** when a selection is active, and **More** (**Drawing aids**, **Pick**, **Shapes**, **Blend**, **Lazy**, **Image**, **Pins**, **Import**, **Text**, **Clear**, **Zoom out/in**, **PNG**, **Video**, **Demo**). **Undo/Redo**, **Selection**, **Transform**, **Fill**, **Guides**, **Symmetry**, **Predictive Stroke (Levels 1–5)**, and **Custom Brush Studio** remain one tap away on the **Lagoon** and **Left Brush Palette** so the top bar stays compact.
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
  - Tap the center core to toggle between your active brush and its corresponding **Eraser**.
  - Tap the top-left badge on the Puck to switch into **Color Puck** mode: scrub the outer ring for **Hue**, and drag horizontally/vertically inside for **Saturation** and **Luminance**.
  - Drag the top-right handle on the Puck to reposition it anywhere on screen; its position is remembered across sessions. You can also hide or show the Brush Puck in **Settings**.
- **Left Floating Brush Palette:** Vertical strip on the left edge with quick category slots (**Pencil, Copic, Paint, Smudge, Studio**), an expandable categorized **Brush Library Drawer**, a direct gear button to edit any preset in **Custom Brush Studio**, and a bottom-pinned live **Color Swatch** plus **Colorless Blender** toggle.

By default, floating panels close immediately on stylus contact and stay closed until reopened, while the dock and HUD widgets auto-hide during active strokes and restore when you pause. Automatic hiding can be toggled in **Settings**.

## Navigate and draw

| Input | Default behavior |
|---|---|
| Stylus drag | Use the active drawing/editing tool; pressure, tilt, azimuth and velocity drive brush dynamics. |
| Eraser-type stylus input | Erase, if the hardware supplies that input type. |
| One finger | Pan the canvas. |
| Two fingers | Navigate with pinch/zoom and canvas rotation; selection transforms use pinch/rotate when a selection is active. |
| Stylus double-tap | Add a bookmark pin. |
| Finger drawing enabled | A single finger draws; two fingers navigate. |

ZoomArt stores drawn geometry in nested local coordinate frames (`LevelTree` / `Camera`). Zooming promotes smoothly into deeper levels, and the bottom-right zoom readout displays current magnification and depth. Use the Lagoon **View** wedge or toolbar to **Reset Infinite Zoom** or **Fit to Screen**. Deep zoom has resource and precision limits, and imported photographs retain their original pixel resolution.

## Custom Brush Studio and Brush Library

Open any category in the **Left Brush Palette** to choose from **25 built-in Sketchbook-inspired brushes**:

| Category | Built-in presets |
|---|---|
| Primary / Pencils | Technical Pencil, HB Pencil, 2B Pencil, Charcoal, Pastel, Fountain Pen, Ballpoint Pen, Inking Pen |
| Markers | Chisel Tip Marker, Fine Tip Marker, Brush Marker, Copic Blending Marker (alpha-accumulation glaze mode) |
| Airbrushes & Paint | Soft Airbrush, Hard Airbrush, Watercolor Wash, Wet Oil Brush, Acrylic Flat, Gouache, Palette Knife |
| Smudge, Blur & Erasers | Smear, Blend, Blur, Sharpen, Hard Eraser, Soft Kneaded Eraser |

Tap **Studio** (or the gear icon on any preset row) to launch the **Custom Brush Studio** modal:

- **Properties tab:** Size, Opacity, Flow, Hardness, Roundness, Stamp Spacing, Scatter, Streamline stabilization, Rotation Jitter, Follow-Stroke Direction, Start/End Taper, and Tip Sharpness.
- **Texture tab:** Dual-texture grain selector (**None, Canvas, Cold Press Watercolor, Rough Tooth, Marker Bleed, Halftone**) with Grain Scale, Depth, Contrast, and World-Space vs. Screen-Space texture scaling.
- **Dynamics tab:** Interactive touch-draggable cubic Bezier response curves for **Pressure → Size** and **Pressure → Opacity** (with Linear, Soft Touch, Firm Press, and S-Curve presets) plus **Tilt → Size**, **Tilt → Opacity**, **Velocity → Size**, and **Velocity → Scatter**.
- **Wet Mix tab:** Paint Load, Wet Mix/Pull, Dilution, Copic-style **Glaze Mode**, and per-dab **Hue, Saturation, and Brightness Jitter**.
- **Live Scratchpad & JSON Presets:** Test strokes immediately inside the modal scratchpad before tapping **Save Brush**, **Duplicate**, **Reset to Default**, or **Import/Export JSON**. Custom presets are stored under the **Custom Brushes** category and persist on device.

The classic **Brush Atelier** panel (with **Ink Lab** and **Replay**) also remains available from the toolbar **Brush** button.

## Guides, symmetry, predictive stroke and flood fill

- **Drawing Guides:** Choose **Straight Ruler, Ellipse Guide, French Curve** (with 3 curve profiles), or **Perspective Grid** from the top toolbar or Lagoon **Guides** wedge. Drag the guide's center handle to reposition or rotate it; strokes project cleanly onto the active guide while preserving infinite-zoom vector coordinates.
- **Dynamic Symmetry:** Offers **Off, Vertical, Horizontal, 4-Way**, and **Radial Symmetry (2 to 16 axes)**. Axes center on the view, display live symmetry copies as you draw, and commit as a single atomic Undo/Redo step. Guides never appear in exports.
- **Predictive Stroke (Levels 1–5):** Level 0 uses direct input. Levels 1–5 apply progressive non-destructive curve smoothing during live preview; levels 2–5 also detect and snap straight lines, circles, ellipses, and circular arcs when you lift the stylus.
- **Stabilization:** **Rope**, **Weighted**, and **Finish** smoothing modes remain available alongside **Streamline** in Custom Brush Studio.
- **Flood Fill:** Tap **Fill** in the top toolbar to choose **Solid**, **Linear Gradient**, or **Radial Gradient** fill with an adjustable **Tolerance** slider. Tap a closed region (or drag for gradient direction) to fill the active layer.

## Color, erasing and undo

Tap the pinned **Color Swatch** on the Left Brush Palette, the **Color** toolbar chip, or switch the Brush Puck to **Color Puck** mode to pick colors. Use **Colorless Blender** on the left palette for unpigmented wet blending. **Pick** arms the eyedropper to sample any color from the canvas.

**Erase** (or tapping the center of the Brush Puck) switches to erasing. The vector eraser cuts supported ink into surviving fragments on the active layer; **Undo** restores the completed gesture. Locked layers reject edits.

Undo history is an editing aid, not a backup across restarts. Use named checkpoints and exported `.zoomart` archives for versions you want to keep.

## Layers and selections

Tap **Layers** in the top toolbar to open the floating **Layer Stack**:

- **Header controls:** Active-layer **Blend Mode** picker exposing all **11 Blend Modes** (**Normal, Multiply, Screen, Overlay, Darken, Lighten, Color Dodge, Color Burn, Soft Light, Hard Light, Add/Glow**), a sleek active-layer **Opacity** track, and a collapse chevron.
- **Per-layer cards:** Live miniature layer thumbnail, active radio toggle, tappable name to rename, visibility checkbox, **Lock/Unlock**, **α Lock** (Alpha Lock — constrains new strokes to existing layer opacity), **Clip** (Clipping Mask — clips to the layer directly below), **Dup**, quick blend cycle, **Up/Dn** or long-press drag reorder, delete (**X**), and per-layer opacity slider.
- **+ Add layer** inserts a new sheet above the active layer. Layers and zoom levels are independent: one layer can hold details across many zoom levels.

Choose **Select** to switch between **Marquee**, **Lasso**, and **Magic Wand** selection modes. Drag inside a selection to move it, drag handles or use two-finger pinch/rotate to transform it, and use the contextual **Delete, Flip, and Rotate** actions. Locked content is protected.

## Shapes, images, text, pins and tours

- **Shapes & Blend:** **More → Shapes** draws vector primitives with live preview; **More → Blend** adjusts smudge strength.
- **Add Image / Text:** Import photos onto a new layer (with opacity, lock, display filters, and **Trace** mode) or place vector-crisp text overlays onto the active layer.
- **Pins and Video Tours:** Double-tap with the stylus to place a bookmark pin at the current location and zoom depth. Open **More → Pins** to fly between bookmarks, or **More → Video** to export an MP4 camera tour.

## Save, reopen and back up

ZoomArt maintains a working session using incremental crash-safe journaling (`SessionJournal`) alongside the autosave interval selected in Settings and saving when the activity pauses. Atomic background commits keep your previous good save safe if an unexpected interruption occurs, though local autosave is still not a replacement for an external `.zoomart` backup.

**Studio → Save copy** creates a named checkpoint of the current session. A checkpoint is a saved snapshot, not a continuously updated project tab. After editing an opened checkpoint, use Save copy again to retain another version.

The studio shows artwork thumbnails and modification dates. **Search projects** filters by name. Larger libraries use **Previous** and **Next** pages of up to 24 cards. Thumbnails fit the saved visible artwork on a white background and are cached locally. Recovery and trashed projects also receive previews.

Tap a checkpoint card to choose:

| Action | What it does |
|---|---|
| Open drawing | Open the saved snapshot as the current working session. |
| Rename | Change the checkpoint's name. |
| Duplicate | Create another saved copy. |
| Export portable archive | Queue a background `.zoomart` export containing the document and referenced images. |
| Trash | Move the checkpoint into recoverable local trash after confirmation. |

Portable `.zoomart` archive imports and exports run via a resumable background queue with live progress, **Retry**, **Cancel**, and **Dismiss** controls in **Your studio**. Use **Clean unused** in **Your studio** to safely reclaim unreferenced imported image files that are no longer used by your active session, checkpoints, recovery backups, or Trash.

Use **Trash** at the top of the library to restore trashed projects. To move a drawing to another device, export a portable `.zoomart` archive and use **Studio → Import** on the destination device. Uninstalling the app or clearing app data removes local sessions, checkpoints, trash, and device-local custom brush presets.

## Export pictures and video

**More → PNG** (or Lagoon **File → Export PNG**) opens an **Export preview** for **Current view** or **Entire drawing**. Verify framing and tap **Save image**, or Cancel without creating a file. Editing guides and live strokes are omitted from exports.

**More → Video** creates an MP4 zoom tour using bookmark views and shows a poster frame when available. For editable transfers, export a portable `.zoomart` project archive instead.

## Settings, motion and troubleshooting

Settings includes default brush, automatic panel hiding, finger drawing, autosave interval, dock orientation, **Mirror Lagoon to bottom-right (left-handed)**, and **Show floating Brush Puck**. Android's animation setting and Battery Saver pause ambient orbital motion without affecting your drawing.

ZoomArt supports **English**, **Spanish**, **French**, and **Arabic (RTL)** layouts, adapts HUD panels and drawers when resizing across split-screen or portrait/landscape transitions, and provides TalkBack and Switch Access support across the corner Lagoon, floating Brush Puck, Dynamics curves, and Layer opacity scrubber.

| Symptom | Check |
|---|---|
| My finger moves the view instead of drawing | Enable finger drawing in Settings, or use a stylus. |
| Ink does not appear | Active layer visibility, Lock, Alpha Lock, Clipping Mask, brush opacity, active tool, or active Guide constraint. |
| Floating palettes are hidden | Tap the corner Lagoon **UI** wedge (or **Show tools**) to restore all palettes. |
| The brush feels delayed | Reduce **Streamline** in Brush Studio, lower **Predictive Stroke** level, or reduce **Stabilizer** radius. |
| A saved drawing seems unchanged | Checkpoints are snapshots; create a new Save copy after editing. |
| An image looks pixelated | Imported images have finite pixel resolution. |
| Large drawings respond slowly | Save a checkpoint before editing very complex scenes; tile caching accelerates static dense layers while glaze/blend strokes stay exact. |

This build passes 309 automated local unit and Robolectric tests (across 40 suites) including accessibility, multi-language/RTL, large-font, durability, archive-queue, dense-tiling, and multi-window checks, alongside debug and release lint and release APK/AAB packaging. On-device USB tablet and phone S Pen instrumentation runs remain to be executed on physical hardware. See [release readiness](RELEASE_HARDENING.md) for current verification evidence and limits.

# ZoomArt brand and icon system

## Identity

**Name:** ZoomArt. **Descriptor:** an Android drawing studio for layered ink and deep-zoom exploration. **Tagline:** “A little mark. An endless world.” The tagline is expressive brand copy, not a technical guarantee of unlimited precision or storage.

The orbital mark combines nested rings with a drawing nib: navigation and making a mark in one symbol. Lavender and teal rings express depth; a warm copper nib identifies the act of drawing. Keep the mark on a quiet background with at least one nib-width of clear space. Do not distort it or add shadows inside its linework.

[Vector mark](brand/zoomart-mark.svg) · [Icon catalog](brand/icon-catalog.svg)

## Palette

| Role | Color |
|---|---|
| Deep background | `#111929` |
| Violet atmosphere | `#29233B` |
| Teal atmosphere | `#173039` |
| Lavender orbit / dark-surface controls | `#C7A1FF` |
| Teal orbit | `#88DFD0` |
| Copper nib / warm emphasis | `#FFC38A` |
| Active tool / puck highlight amber | `#FFAD01` |
| Primary text / icon strokes | `#F4F1FA` |
| Supporting text | `#C7C4D5` |

Amber remains a distinct selected-tool indicator. On pale Atelier surfaces, use darker control tints rather than pale lavender to preserve contrast. Avoid placing text directly over bright particles. Legacy blue resource names remain for compatibility; the orbital palette is the current brand identity.

## Semantic HUD overlay tokens (`StudioOverlayTokens`)

All Sketchbook Tablet + Pro hybrid HUD widgets (`LagoonMenuView`, `BrushPuckView`, `LeftBrushPaletteView`, `BrushStudioModal`, and enhanced `LayersPanel` cards) map strictly onto ZoomArt's orbital palette through `ui/glass/StudioOverlayTokens.kt` without altering `colors.xml`, `studio_theme.xml`, or `Brand`, while `GlassStyle` secondary text tokens (`TEXT_SECONDARY` `#B0B8C2`, `LIGHT_INK_SECONDARY` `#555555`) are tuned so primary and supporting labels meet WCAG AA >= 4.5:1 contrast:

- **Floating surfaces:** Translucent `#111929` glass cards and vertical strips with subtle hairline borders so the infinite-zoom canvas remains unobstructed.
- **Lagoon wedges:** Idle orbital slate wedges shifting to translucent violet (`#29233B`) on touch and warm amber accent arcs on active/flick gestures.
- **Brush & Color Puck rings:** Deep orbital dark core with amber (`#FFAD01` / `#FFC38A`) size ring, teal (`#88DFD0`) opacity ring, and crisp light telemetry labels.
- **Brush Studio & Layer cards:** Translucent orbital surface cards with lavender (`#C7A1FF`) / teal (`#88DFD0`) Bezier curve handles and active amber borders.

## Toolbar icons

The original vector family uses a **24×24 viewport**, **1.65-unit rounded strokes**, round joins and optical padding. Paths describe recognizable actions rather than decorative silhouettes: a nib for Brush, an eraser with a cut edge, a pipette, stacked layers, a map pin, a file-plus for New, adjustment rails for Settings and three dots for More.

Icons inherit the control tint and remain legible in selected/disabled states. Do not encode meaning through color alone. Keep a visible label where space permits and a complete accessibility description. Preserve minimum 48 dp interactive targets; the artwork itself is 24 dp. Avoid adding details that disappear at normal toolbar size.

The catalog is generated from the same path definitions used by Android resources. These paths were authored for this project; no external icon pack or attribution dependency was added. Future changes should update both the Android resources and catalog.

## Launcher

`ic_launcher_foreground.xml` uses the same nib-and-orbit mark, padded within the adaptive-icon viewport. `launcher_background.xml` provides the dark atmospheric gradient. Round and normal launcher resources use the same adaptive layers. API 33+ resources include a monochrome layer for launchers that support themed icons; its final color and masking are controlled by the launcher.

Keep the application ID and display name stable. Updating these assets does not migrate or rename saved projects. The older raster logo files are retained as historical assets and are not the current title or launcher identity.

## Typography, surfaces and motion

Use the system sans-serif family: bold for the product name, medium for section labels, regular for explanatory text. Use sentence case in controls. The title, Settings and library share the animated orbital backdrop. Dock, Lagoon, Puck, Left Brush Palette, and panel shells use quieter dark-glass treatments; dialogs share the static gradient.

Decorative motion pauses during drawing, while hidden/unfocused, when system animations are disabled and in Battery Saver. It must not become part of exported artwork. The current ambient animation is deliberately capped below full display refresh; do not advertise it as a 90/120 fps renderer. See [theme implementation](STUDIO_THEME.md) for lifecycle and performance details.

## Guide, Brush Studio and workspace presentation

The title screen includes an open-book User Guide icon in the same rounded vector style. The offline guide uses native selectable text and a Topics picker. Custom Brush Studio and Ink Lab render live strokes through the real dual-texture stamp renderer. Artwork thumbnails fit saved visible artwork without distortion on a neutral field, and editing guides (Rulers, Perspective Grid, Symmetry axes, Puck preview HUD) are never included in exports. See [Hybrid Studio Architecture](HYBRID_STUDIO.md) and [Workspace tools](WORKSPACE_TOOLS.md).

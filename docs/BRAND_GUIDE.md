# ZoomArt brand and icon system

## Identity

**Name:** ZoomArt. **Descriptor:** an Android drawing studio for layered ink and deep-zoom exploration. **Tagline:** “A little mark. An endless world.” The tagline is expressive brand copy, not a technical guarantee of unlimited precision or storage.

ZoomArt's **Atelier Gold & Peacock Teal** mark combines an infinity ribbon with a diagonally piercing pencil in brushed gold and luminous peacock teal over matte obsidian stardust. The mark captures continuous zoom depth and tactile mark-making in one emblem. Keep the mark on dark matte/obsidian surfaces with generous clear space; do not stretch, crop, or add muddying shadows inside its metallic strokes.

[Vector mark](brand/zoomart-mark.svg) · [Icon catalog](brand/icon-catalog.svg) · [Hero banner](brand/zoomart-banner.jpg)

## Palette

| Role | Hex | Usage |
|---|---|---|
| Obsidian Base | `#0D0C0B` / `#121110` | Canvas workspace dark base, matte title backdrop ground, smoked-glass scrim |
| Deep Teal Enamel | `#0E2D33` / `#16424A` / `#0A2126` | Floating HUD containers, Top Pill, Left Palette, Lagoon dial, Studio modal & inactive chips |
| Luminous Peacock Teal | `#1CA7B8` / `#4EDCE6` | Primary peacock accent, Brush Puck opacity radial arc, subtle enamel stardust shimmer |
| Brushed Brass / Gold | `#D9A441` / `#F3CF7A` / `#8C5E2A` | Burnished brass borders, bevels, corner/midpoint diamond studs, active icons & gold wordmark |
| Burnished Copper / Active Glow | `#C8652B` / `#F09446` | Active tool radial fill (`Quick Tools`, `Pencil`, active chips), active mode badge & Lagoon hover wedge |
| Warm Champagne Ivory & Parchment | `#F3E7D2` / `#C7BBA6` | Primary text/inactive icon strokes (`#F3E7D2`) & supporting secondary copy (`#C7BBA6`) |
| Pale Atelier Parchment | `#F5EFE4` / `#FBF8F2` / `#1B1815` | High-contrast light reading panel variant (`Brush Atelier`), ink `#1B1815`, secondary `#534A3F` |

Warm copper/amber (`#C8652B` / `#F09446`) with brushed gold (`#F3CF7A`) highlights remains the unmistakable selected-tool state indicator. Legacy resource names in `colors.xml` (`brand_orbit_lavender`, `brand_blue`, `brand_navy`) remain mapped to the Atelier palette for source compatibility.

## Semantic HUD overlay tokens (`StudioOverlayTokens` & `AtelierChromeDrawable`)

All Sketchbook Tablet + Pro hybrid HUD surfaces (`FloatingPanel`, `LagoonMenuView`, `BrushPuckView`, `LeftBrushPaletteView`, `BrushStudioModal`, `HudCustomizeModal`, `QuickToolsPopoverView`, and `LayersPanel`) render allocation-free Atelier chrome through `ui/glass/AtelierChromeDrawable.kt`, `GlassStyle.kt`, and `ui/glass/StudioOverlayTokens.kt`:

- **Responsive Chrome (`AtelierChromeDrawable.isOrnate`):** On tablet / wide viewports, enamel containers draw double-bevel burnished brass framing, corner/midpoint diamond studs, and subtle gold/cyan micro-stardust. On compact phone widths (`< 520dp` or smallest width `< 600dp`), containers automatically step down to a crisp slim brass hairline bevel with micro corner studs so compact labels and autosized controls remain 100% legible without clipping.
- **Floating Enamel Surfaces:** Deep teal-slate enamel gradient (`#143A42` → `#0E2D33` → `#0A2126`) framed in brushed brass (`#D9A441` / `#F3CF7A` / `#8C5E2A`) with a subtle specular top-edge sheen.
- **Active Tool State:** Burnished copper-amber vertical glow gradient (`#8F3D18` → `#C8652B` → `#F09446`) with luminous gold rim and `#F3CF7A` icon/label highlight.
- **Brush Size / Opacity Medallion (`BrushPuckView`):** Ornate circular brass/teal astrolabe bezel (`hud_puck_medallion_bezel.webp`, transparent core) framing crisp live readout text (`3px / 100%`), brushed-gold size ring, and luminous peacock cyan (`#4EDCE6`) opacity ring.
- **Corner Lagoon Dial (`LagoonMenuView`):** Quarter-circle teal enamel wedges framed by ornate brass astrolabe trim (`hud_lagoon_astrolabe_trim.webp`), warm copper active hover wedge (`#8F3D18`), and brushed-gold dividers.
- **Zoom / Level Capsule (`ZoomableCanvasView`):** Bottom-right beveled dark teal enamel pill with burnished brass rim displaying zoom scale and brushed-gold level indicator (`0.1x · level 0`), pulsing gold briefly on zoom-level crossings.

## Raster Brand Assets (`res/drawable-nodpi/`, `brand/`, `docs/brand/`)

High-detail hero artwork authored via Nano Banana 3 with verified alpha cutouts and safe-zone framing:
- **Hero Infinity-Pencil Emblem:** `app/src/main/res/drawable/zoomart_icon_512.png`, `zoomart_icon_180.png`, `brand/zoomart_icon_512.png`, `brand/apple_touch_icon_180.png`, `brand/favicon.ico`, plus `res/drawable-nodpi/ic_launcher_foreground_art.png` (center-padded inside the 66% adaptive icon safe zone).
- **Matte-Obsidian Impasto Backdrop:** `res/drawable-nodpi/studio_impasto_backdrop.webp` (gold, burnished copper, and peacock teal impasto strokes behind the central smoked-glass card on `TitleActivity`, `ProjectLibraryActivity`, and `SettingsActivity` using aspect-preserving `CENTER_CROP` framing).
- **Ornate HUD Medallion & Astrolabe Art:** `res/drawable-nodpi/hud_puck_medallion_bezel.webp` and `res/drawable-nodpi/hud_lagoon_astrolabe_trim.webp`.
- **Showcase Banners:** `docs/brand/zoomart-banner.jpg` and `docs/brand/zoomart-banner-large.jpg`.

## Toolbar icons

All **28** action/tool icons in `app/src/main/res/drawable/ic_*.xml` plus `ic_studio_mark.xml` share a unified **24×24 viewport**, uniform **1.7-unit rounded strokes**, round caps/joins, and `#F3E7D2` champagne-ivory default stroke tint so active/inactive states swap cleanly without muddying details. Paths express clear studio silhouettes: nib, cut eraser, pipette, stacked layers, map pin, file-plus, sliders, infinity-inspired menu dots, and open User Guide book.

Icons preserve minimum **48 dp** interactive touch targets, complete accessibility content descriptions, and two-tone active illumination (`#F3CF7A` gold highlight on `#C8652B`/`#F09446` copper glow pill). `docs/brand/icon-catalog.svg` is generated from the exact same icon vector geometry as the Android XML drawables.

## Launcher

`ic_launcher_foreground.xml` centers `ic_launcher_foreground_art.png` inside the Android adaptive-icon safe zone so circular, squircle, and rounded-square launcher masks never clip the pencil tip or infinity loops. `launcher_background.xml` provides the dark obsidian gradient ground (`#0D0C0B` / `#162328`). `ic_launcher_monochrome.xml` renders a clean single-color infinity-pencil silhouette for Android 13+ themed icons.

Keep the application ID (`com.example.zoomart`) and display name (`ZoomArt`) stable so updates install in-place without disturbing existing user artwork.

## Typography, surfaces and motion

Use the system sans-serif family: bold warm brushed-gold styling (`#F3CF7A`) for `ZoomArt` display titles, medium champagne-ivory labels for interactive pills/chips, and warm parchment secondary copy. **Title**, **Your Studio**, and **Settings** share the impasto obsidian backdrop (`StudioBackdrop(impasto = true)`) with a centered smoked-glass card framed in a subtle brass hairline (`TitleActivity`) and frosted teal-glass pill buttons.

`Springs` (`ui/glass/Springs.kt`) drives interruptible physics for tactile button presses (`0.94f` press scale + `CLOCK_TICK` haptic), spring-anchored icon nudges (`TILT`, `SPIN_CCW`, `SPIN_CW`, `PULSE`), anchor-vector panel popovers (`showPopFromAnchor`), smooth tint transitions (`crossfadeTint`), staggered menu/card entrances (`35ms` step), and auto-hide HUD fades using transient `View.LAYER_TYPE_HARDWARE` only while animations are in flight. All decorative motion and spring transitions respect `Settings.Global.ANIMATOR_DURATION_SCALE` (`Springs.enabled()`) and suspend ambient backdrop motion during active stylus/touch canvas strokes and Battery Saver. See [theme implementation](STUDIO_THEME.md) for lifecycle details.

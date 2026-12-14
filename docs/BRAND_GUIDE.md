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

## Spatial 3D Lighting & Elevation Rig

Every HUD container, medallion, and floating card shares a single physical lighting rig and elevation stack (`GlassStyle.kt`, `AtelierChromeDrawable.kt`, `AtelierShaders.kt`, `AtelierBlur.kt`):

- **315° Key Light & Copper Rim Bounce:** Top-left champagne-gold highlight (`#FCE4A6`) transitions across brushed antique brass (`#C9923B`) to a deep burnished bronze underside (`#5C3A16`), paired with a warm burnished-copper rim bounce on lower-right inner edges and active controls.
- **Surface Depths (`RECESSED_WELL` & `SCULPTED_PILL`):** Tool slots sit as inset teal-enamel wells (`RECESSED_WELL`), while primary toggles and status capsules (`Hide tools`, zoom capsule, active-mode badge) render as double-beveled brass plates with 4-facet diamond finials (`SCULPTED_PILL`).
- **Stratified Z-Elevation & Tinted Shadows:** `Z=0dp` canvas/impasto ground, `6dp` docked HUD bars, `10dp` Brush Puck medallion and frosted title card, `14dp` floating tool panels/popovers and title hero plane, and `20dp` blocking modals—grounded with deep obsidian/teal ambient (`0xCC061013`) and spot (`0xE6050D10`) shadow tints across unclipped `OverlayLayer` bounds.
- **API-Tiered Shaders & Blur:** Android 13+ (API 33+) runs cached AGSL `RuntimeShader` brass metallic sheen and frosted glass Fresnel rim lighting (frozen during live strokes via `strokeActive`); API 28–32 renders matching multi-stop Canvas bevel gradients alongside `AtelierBlur` cross-API StackBlur.

## Semantic HUD overlay tokens (`StudioOverlayTokens` & `AtelierChromeDrawable`)

All Sketchbook Tablet + Pro hybrid HUD surfaces (`FloatingPanel`, `LagoonMenuView`, `BrushPuckView`, `LeftBrushPaletteView`, `BrushStudioModal`, `HudCustomizeModal`, `QuickToolsPopoverView`, and `LayersPanel`) render allocation-free Atelier chrome through `ui/glass/AtelierChromeDrawable.kt`, `GlassStyle.kt`, and `ui/glass/StudioOverlayTokens.kt`:

- **Responsive Chrome (`AtelierChromeDrawable.isOrnate`):** On tablet / wide viewports, enamel containers draw double-bevel burnished brass framing, corner/midpoint diamond studs, filigree scrollwork, and subtle gold/cyan micro-stardust. On compact phone widths (`< 520dp` or smallest width `< 600dp`), containers automatically step down to a crisp slim brass hairline bevel with micro corner studs so compact labels and autosized controls remain 100% legible without clipping.
- **Floating Enamel Surfaces:** Deep teal-slate enamel gradient (`#143A42` → `#0E2D33` → `#0A2126`) framed in 3D beveled brushed brass (`#FCE4A6` / `#D9A441` / `#C9923B` / `#5C3A16`) with a subtle specular top-edge sheen.
- **Active Tool State:** Burnished copper-amber vertical glow gradient (`#8F3D18` → `#C8652B` → `#F09446`) with luminous gold rim, `#F3CF7A` icon/label highlight, and `+2dp` spring `translationZ` lift.
- **Brush Size / Opacity Medallion (`BrushPuckView`):** Ornate 3D circular brass/copper astrolabe compass bezel (`hud_puck_medallion_bezel.webp`, `132dp` bezel inside `148dp` view bounds, `outlineProvider = null`, `elevation = 0f`, `translationZ = 10dp`) using a position-invariant silhouette drop shadow, live readout text (`3px / 100%`), brushed-gold size ring, luminous cyan (`#4EDCE6`, `atelier_icon_cyan`) opacity ring, and 3 interactive `#4EDCE6` cyan vector icons seated inside the Top-Left (`MODE_TOGGLE`), Top-Right (`REPOSITION_HANDLE`), and Bottom-Right (`QUICK_MENU`) corner brass sockets (with Bottom-Left decorative).
- **Corner Lagoon Dial (`LagoonMenuView`):** Quarter-circle teal enamel wedges with soft radial feathered drop shadow, beveled spoke dividers, collar rivets, ornate brass astrolabe trim (`hud_lagoon_astrolabe_trim.webp`), warm copper active hover wedge (`#8F3D18`), `#4EDCE6` cyan sector/hub glyphs, and full sector labels rendered cleanly outside the brass rim in dark scrim capsules (`0xE2081B20`).
- **Zoom / Level Capsule (`ZoomableCanvasView`):** Bottom-right beveled dark teal enamel pill with 4-facet diamond end-caps displaying zoom scale and brushed-gold level indicator (`0.1x · level 0`), pulsing gold briefly on zoom-level crossings and paired with the elevated dynamic active-mode pill (showing active brush preset/tool names such as `HB Pencil · P4`, `Copic Blending Marker`, or `Select · Marquee`).

## Raster Brand Assets (`res/drawable-nodpi/`, `brand/`, `docs/brand/`)

High-detail hero artwork authored via Nano Banana 3 with verified alpha cutouts and safe-zone framing:
- **Hero Infinity-Pencil Emblem & Nebula:** `res/drawable-nodpi/zoomart_hero_nebula.webp` (full swirling gold/cyan stardust nebula + bokeh hero emblem used on `TitleActivity` and banners), plus clean un-haloed icon cutouts in `app/src/main/res/drawable/zoomart_icon_512.png`, `zoomart_icon_180.png`, `brand/zoomart_icon_512.png`, `brand/apple_touch_icon_180.png`, `brand/favicon.ico`, and `res/drawable-nodpi/ic_launcher_foreground_art.png` (center-padded inside the 66% adaptive icon safe zone).
- **Sculpted 3D Brushed-Gold Wordmark:** `res/drawable-nodpi/zoomart_wordmark.webp` (rendered via `AtelierWordmarkView` with `SRC_ATOP` AGSL metallic sheen on API 33+ and Canvas fallback on older APIs).
- **Matte-Obsidian Impasto Backdrop:** `res/drawable-nodpi/studio_impasto_backdrop.webp` (gold, burnished copper, and peacock teal impasto strokes behind the central StackBlur smoked-glass card on `TitleActivity`, `ProjectLibraryActivity`, and `SettingsActivity` using aspect-preserving `CENTER_CROP` framing).
- **Ornate HUD Medallion & Astrolabe Art:** `res/drawable-nodpi/hud_puck_medallion_bezel.webp` and `res/drawable-nodpi/hud_lagoon_astrolabe_trim.webp`.
- **Showcase Banners:** `docs/brand/zoomart-banner.jpg` and `docs/brand/zoomart-banner-large.jpg`.

## Toolbar icons

All **28** action/tool icons in `app/src/main/res/drawable/ic_*.xml` share a unified **24×24 viewport**, uniform **1.7-unit rounded strokes**, round caps/joins, and the canonical **`@color/atelier_icon_cyan` (`#4EDCE6`)** stroke token matching the Brush Puck's inner luminous cyan slider arc (`GlassStyle.ICON_CYAN` / `StudioOverlayTokens.PUCK_RING_OPACITY`), kept consistent across toolbars, Left Palette (`◍`/`≋` non-emoji symbols), Puck corner sockets, Lagoon dial, floating panel **✕** buttons, modals, and `TitleActivity`/`ProjectLibraryActivity`/`SettingsActivity`. `ic_launcher_monochrome.xml` and hero brand emblems remain unaffected.

Icons preserve minimum **48 dp** interactive touch targets, complete accessibility content descriptions, dimmed **40% alpha** (`ICON_CYAN_DISABLED`) when disabled (e.g. unavailable Undo/Redo or Resume), and a recessed dark obsidian-teal jewel icon well / shadow backing on warm `#C8652B`/`#F09446` active copper-amber tiles so luminous cyan linework maintains crisp legibility. `docs/brand/icon-catalog.svg` is generated from the exact same icon vector geometry and `#4EDCE6` color as the Android XML drawables.

## Launcher

`ic_launcher_foreground.xml` centers `ic_launcher_foreground_art.png` inside the Android adaptive-icon safe zone so circular, squircle, and rounded-square launcher masks never clip the pencil tip or infinity loops. `launcher_background.xml` provides the dark obsidian gradient ground (`#0D0C0B` / `#162328`). `ic_launcher_monochrome.xml` renders a clean single-color infinity-pencil silhouette for Android 13+ themed icons.

Keep the application ID (`com.example.zoomart`) and display name (`ZoomArt`) stable so updates install in-place without disturbing existing user artwork.

## Typography, surfaces and motion

Use the system sans-serif family: sculpted 3D brushed-gold geometric lettering (`zoomart_wordmark.webp` via `AtelierWordmarkView`) for the `ZoomArt` hero title, lighter warm ivory (`#D6CBB8`) for the tagline, medium champagne-ivory labels alongside `#4EDCE6` luminous cyan icons inside sleek `9dp` rounded frosted teal-glass pill buttons (`FROSTED_PILL`), and warm parchment secondary copy. **Title**, **Your Studio**, and **Settings** share the impasto obsidian backdrop (`StudioBackdrop(impasto = true)`); `TitleActivity` layers a cached `AtelierBlur` frosted smoked-glass card (`Z=10dp`, zero child blurring) beneath the floating hero emblem + stardust nebula (`Z=14dp`).

`Springs` (`ui/glass/Springs.kt`) drives interruptible physics for tactile button presses (`0.94f` press scale + `CLOCK_TICK` haptic), spring-anchored icon nudges (`TILT`, `SPIN_CCW`, `SPIN_CW`, `PULSE`), anchor-vector panel popovers (`showPopFromAnchor`), smooth tint transitions (`crossfadeTint`), staggered menu/card entrances (`35ms` step), and auto-hide HUD fades using transient `View.LAYER_TYPE_HARDWARE` only while animations are in flight. All decorative motion and spring transitions respect `Settings.Global.ANIMATOR_DURATION_SCALE` (`Springs.enabled()`) and suspend ambient backdrop motion during active stylus/touch canvas strokes and Battery Saver. See [theme implementation](STUDIO_THEME.md) for lifecycle details.

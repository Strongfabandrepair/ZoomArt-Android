<p align="center">
  <img src="docs/brand/zoomart-banner.jpg" alt="ZoomArt — A little mark. An endless world." width="100%" />
</p>

<p align="center">
  <a href="https://github.com/Strongfabandrepair/ZoomArt-Android/actions/workflows/android.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/Strongfabandrepair/ZoomArt-Android/android.yml?branch=main&label=CI&style=flat-square&color=88DFD0" alt="CI Status" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026%E2%80%9336)-C7A1FF?style=flat-square&logo=android&logoColor=111929" alt="Android API 26-36" />
  <img src="https://img.shields.io/badge/Kotlin-JDK%2017-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin / JDK 17" />
  <img src="https://img.shields.io/badge/Version-0.7.0%20(dev)-FFC38A?style=flat-square&logo=android&logoColor=111929" alt="Version 0.7.0" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-F4F1FA?style=flat-square" alt="MIT License" />
  </a>
</p>

# ZoomArt

**A little mark. An endless world.**

ZoomArt is an Android infinite-zoom drawing studio combining a **Sketchbook Tablet + Sketchbook Pro hybrid workspace** with a **Custom Brush Studio** and nested local zoom-coordinate rendering. Its orbital dark-glass visual identity unifies the animated welcome screen, corner **Lagoon** marking menu, draggable **Brush Puck**, vertical **Brush Palette**, floating **Layer Stack**, and searchable project library.

> **Development Status:** Currently **0.7.0** (pre-release) for **Android 8.0+ (API 26)**, targeting **API 36**. Deep zoom has resource and precision limits; imported images remain raster images.

---

## Start Here

- **[User Guide](docs/USER_GUIDE.md)** — drawing, Lagoon & Brush Puck gestures, Custom Brush Studio, guides, symmetry, layers, projects, and exports (also bundled offline in the app).
- **[Hybrid Studio Architecture](docs/HYBRID_STUDIO.md)** — spatial HUD layout, Lagoon marking menu, Brush/Color Puck, Custom Brush Engine, and overlay tokens.
- **[Documentation Index](docs/README.md)** — current references and historical engineering records.
- **[Brand & Icon System](docs/BRAND_GUIDE.md)** — orbital palette, semantic overlay tokens, vector artwork, adaptive launcher, and icon catalog.
- **[Release Hardening](docs/RELEASE_HARDENING.md)** — measured performance, verification, and remaining release work.
- **[Changelog](CHANGELOG.md)** — development snapshot history.

---

## What Is Implemented

- **Sketchbook Tablet + Sketchbook Pro Hybrid HUD:**
  - **Bottom-Left Corner Lagoon:** Quarter-circle 6-wedge radial marking menu (*File/Canvas*, *Edit/Transform*, *Brush & Color*, *Tools/Guides*, *View/Navigation*, *UI Visibility Toggle*) supporting tap submenus, press-drag-release flick gestures, outside-arc canvas passthrough, and a left-handed bottom-right mirror option in Settings.
  - **Floating Dual-Ring Brush Puck & Color Puck:** Draggable overlay with horizontal brush-size scrubbing (with live center-viewport concentric preview), vertical opacity/flow scrubbing, center-tap Brush ↔ Eraser toggle, and a Color Puck mode for Hue ring + Saturation/Luminance scrubbing.
  - **Top Floating Minimalist Pill Toolbar:** Undo/Redo, Selection (*Marquee*, *Lasso*, *Magic Wand*), Transform, Flood Fill (*Solid*, *Linear Gradient*, *Radial Gradient* + tolerance), Drawing Guides, Dynamic Symmetry, Predictive Stroke (Levels 1–5), Add Image/Text, Brush Studio, Layers, and remembered `Hide tools`/`Show tools`.
  - **Left Floating Brush Palette & Tool Drawer:** Quick-access vertical category slots, expandable categorized Brush Library Drawer, Studio edit launcher, and a pinned live Color Swatch + Colorless Blender toggle.
  - **Right Floating Layer Stack:** Live miniature layer thumbnails, visibility, lock, undoable **Alpha Lock** and **Clipping Mask**, header active-layer opacity track, per-layer opacity sliders, drag/button reorder, and **11 Blend Modes** (`Normal`, `Multiply`, `Screen`, `Overlay`, `Darken`, `Lighten`, `Color Dodge`, `Color Burn`, `Soft Light`, `Hard Light`, `Add/Glow`).
- **Custom Brush Engine & Brush Studio:**
  - Parametric, JSON-serializable `BrushPreset` schema with **25 built-in Sketchbook-inspired presets** across *Primary / Pencils*, *Markers* (including **Copic Blending Marker** with true alpha-accumulation glaze mode), *Airbrushes & Paint*, and *Smudge, Blur & Erasers*.
  - Dual-texture stamp + procedural seamless grain pipeline (`Canvas`, `Cold Press Watercolor`, `Rough Tooth`, `Marker Bleed`, `Halftone`) in world-space or screen-space.
  - Interactive cubic Bezier **Stylus Dynamics** curves mapping `MotionEvent` Pressure, Tilt/Azimuth, and Velocity to Size, Opacity, Flow, and Scatter.
  - Start/end taper, tip sharpness, wet mix/paint load/dilution, per-dab HSB jitter, live interactive **Scratchpad**, and JSON preset import/export.
- **Precision Drawing Aids:**
  - **Interactive Guides:** Straight Ruler, Ellipse Guide, French Curve (3 profiles), and Perspective Grid with draggable handles and stroke projection.
  - **Dynamic Symmetry:** Vertical, Horizontal, 4-Way, and **Radial Symmetry (2–16 axes)** with single-step atomic Undo/Redo.
  - **Predictive Stroke (Levels 1–5):** Non-destructive live curve smoothing plus pen-up recognition for straight lines, circles, ellipses, and arcs.
- **Infinite-Zoom Canvas & Resilient Studio Storage:**
  - Nested local zoom-coordinate frames (`LevelTree` / `Camera`), spatial stroke culling (`StrokeIndex`), bookmark flights, searchable project gallery with cached thumbnails, atomic background saves (`SessionWriter`), checkpoints, recoverable trash, portable `.zoomart` archives, PNG framing previews, and MP4 bookmark tours.
- **Orbital Theme & Offline Guide:**
  - Preserved ZoomArt orbital palette (`#111929`, `#29233B`, `#173039`, `#C7A1FF`, `#88DFD0`, `#FFC38A`, `#FFAD01`), original 24-unit vector icon family, power/animation safeguards, and an offline Title-screen User Guide packaged directly from `docs/USER_GUIDE.md`.

---

## Brand & Visual Identity

<p align="center">
  <img src="docs/brand/zoomart-mark.svg" alt="ZoomArt Orbital Mark" width="96" />
</p>

ZoomArt's orbital mark pairs nested lavender (`#C7A1FF`) and teal (`#88DFD0`) depth rings with a warm copper (`#FFC38A`) drawing nib on a deep cosmic backdrop (`#111929`). All new hybrid HUD controls and Custom Brush Studio panels derive their surfaces, rings, and accents from ZoomArt's orbital tokens via `StudioOverlayTokens`.

<details>
<summary>View Toolbar Icon Catalog</summary>
<p align="center">
  <img src="docs/brand/icon-catalog.svg" alt="ZoomArt Toolbar Icon Catalog" width="100%" />
</p>
</details>

See [docs/BRAND_GUIDE.md](docs/BRAND_GUIDE.md) for full palette tokens, semantic overlay tokens, launcher layers, and motion guidelines.

---

## Build & Verify

Use **JDK 17**, **Android SDK 36**, and the checked-in Gradle wrapper (Gradle **9.7.1** / Android Gradle Plugin **8.9.2**). Configure the SDK using `local.properties` or standard Android SDK environment variables (`ANDROID_HOME` / `ANDROID_SDK_ROOT`). Never commit machine-specific paths or signing keys.

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug assembleDebugAndroidTest assembleRelease bundleRelease lintDebug lintRelease --console=plain
```

On macOS/Linux, run `./gradlew` with the same tasks.

| Artifact | Location |
| --- | --- |
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` |
| Unsigned optimized APK | `app/build/outputs/apk/release/app-release-unsigned.apk` |
| Release bundle | `app/build/outputs/bundle/release/app-release.aab` |
| Test / lint reports | `app/build/reports/` |

Install debug and test APKs on a connected device, then run instrumentation tests:

```bash
adb -s DEVICE_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s DEVICE_SERIAL install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s DEVICE_SERIAL shell am instrument -w com.example.zoomart.test/androidx.test.runner.AndroidJUnitRunner
```

The full device suite includes an isolated drawing frame profile. For functional smoke checks alone, pass `-e class com.example.zoomart.DeviceSmokeTest` before the runner component. Back up artwork before testing experimental builds.

---

## Verification & Known Limits

The current Hybrid Studio & Custom Brush Engine snapshot passes **277 local unit & Robolectric tests** and `assembleDebug` with zero failures. Automated coverage spans `BrushPreset` JSON round-trips, all 25 built-in presets (including Copic glaze mode), Bezier `DynamicsCurve` evaluation, `PredictiveStrokeEngine` shape recognition, `DrawingGuideState` constraints, 16-axis radial symmetry undo/redo, all 11 `LayerBlend` modes + alpha-lock/clipping-mask persistence, `LagoonMenuView` wedge resolution & passthrough, `BrushPuckView` brush/color gestures, fullscreen UI toggle, compact/RTL layouts, and infinite-zoom `Camera` level transitions.

On-device tablet smoke tests, release-bundle/release-lint runs, and dense-scene frame profiles from earlier snapshots remain historical until rerun on hardware; production signing and remote CI execution remain unverified. Dense drawings (10,000+ visible strokes), full localization/accessibility audits, physical phone/split-screen coverage, process-death durability, and resumable archive operations remain open release work. See [docs/RELEASE_HARDENING.md](docs/RELEASE_HARDENING.md) for details.

---

## Architecture

ZoomArt uses programmatic Kotlin Android Views with strict canvas/overlay separation and pure-JVM model code:

- **Infinite-Zoom Core:** `Camera`, `LevelTree`, and `StrokeIndex` compose nested local coordinate frames and viewport culling.
- **Brush & Assist Engine:** `BrushSpec`, `BrushPreset` / `BrushPresetCodec`, `BrushTextureCache`, `PredictiveStrokeEngine`, and `DrawingGuideState` power dual-texture stamping, stylus dynamics, predictive geometry, and screen-space guides while storing finalized strokes in level-local world coordinates.
- **Scene & Layer Pipeline:** `DrawingViewModel`, `LayerData` (11 blend modes, alpha lock, clipping mask), and `ZoomableCanvasView` own rendering, flood fill, selections, and touch/stylus routing.
- **Hybrid HUD Layer:** `OverlayLayer` (gesture-isolated sibling above the canvas) hosts the top floating `FloatingPanel` pill dock, 6 draggable tool shells (`BrushPanel`, `LayersPanel`, `PinsPanel`, `ShapesPanel`, `BlendPanel`, `ImagePanel`), and the 4 Sketchbook hybrid HUD widgets (`LeftBrushPaletteView`, `BrushPuckView`, `LagoonMenuView`, `BrushStudioModal`) styled with `StudioOverlayTokens`.
- **Persistence & Export:** `DocumentCodec`, `DocumentValidation`, `SessionWriter`, `ProjectLibrary`, and PNG/MP4 exporters handle atomic background saves, checkpoints, portable `.zoomart` archives, and previews.

---

## Contributing & Policies

- [Contributing Guide](CONTRIBUTING.md)
- [Security Policy](SECURITY.md)
- [Code of Conduct](CODE_OF_CONDUCT.md)
- [License (MIT)](LICENSE)

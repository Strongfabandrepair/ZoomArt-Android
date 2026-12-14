# Atelier studio theme & motion

Full-screen navigation pages (`TitleActivity`, `ProjectLibraryActivity`, `SettingsActivity`) render `StudioBackdrop(impasto = true)`: the matte-obsidian impasto gold/copper/peacock-teal paint backdrop (`studio_impasto_backdrop.webp` drawn via aspect-preserving `CENTER_CROP` matrix scaling) layered with subtle animated gold/cyan/copper stardust particles. Canvas HUD chrome uses deep teal-slate enamel (`#0E2D33` / `#16424A`) framed in burnished brass (`#D9A441` / `#F3CF7A`) via `AtelierChromeDrawable` paired with unified `#4EDCE6` (`atelier_icon_cyan` / `GlassStyle.ICON_CYAN`) UI icons (40% alpha disabled, recessed dark jewel wells behind active copper-amber tiles), while pale reading surfaces (`Brush Atelier`) use warm parchment (`#F5EFE4`) so ink previews and controls remain crisp. `BrushPuckView` uses `outlineProvider = null`, `elevation = 0f`, and `translationZ = 10dp` with a position-invariant silhouette drop shadow to prevent Android spot-shadow crescent artifacts near bottom viewports.

## 3-Plane Title Parallax & Cross-API Frosted Glass

- **3 Spatial Planes (`TitleActivity`, `StudioBackdrop.loadImpastoBitmap`, `AtelierBlur`):**
  - **Plane 1 (Far, `Z=0dp`):** Matte-obsidian impasto backdrop (`studio_impasto_backdrop.webp`) rendered via `CENTER_CROP` with subtle Reduce-Motion-aware scroll parallax separation.
  - **Plane 2 (Mid, `Z=10dp`):** `FrostedCardLayout` crops and downscales (`1/4` resolution) the exact screen-aligned impasto region once per layout change via `AtelierBlur.buildFrostedCardBackdrop(...)` (pure-Kotlin API 26–36 StackBlur), clips it under a warm smoked-charcoal tint (`#AB141210`) + radial amber center glow, and finishes the rim with a 315° gold specular catchlight and AGSL Fresnel sheen on API 33+ (never blurring child controls or recomputing per frame).
  - **Plane 3 (Near, `Z=14dp`):** Floating infinity-pencil emblem + swirling gold/cyan stardust nebula (`zoomart_hero_nebula.webp`), sculpted brushed-gold `ZoomArt` wordmark (`AtelierWordmarkView` rendering `zoomart_wordmark.webp` with `SRC_ATOP` AGSL metallic sheen on API 33+), lighter warm-ivory `#D6CBB8` tagline, and sleek `9dp` rounded frosted teal-glass action buttons.

## API-Tiered GPU Shaders & Fallback (`AtelierShaders`)

- **Android 13+ (API 33+):** `AtelierShaders` creates cached AGSL `RuntimeShader` passes (`createBrassSheenShader`, `createFrostedGlassRimShader`) with strict premultiplied alpha (`half4(rgb * a, a)`) and linear-space gamma (`2.2` <-> `1/2.2`) lighting across brass rims, wordmark highlights, and frosted glass edges. `OverlayLayer` sets `AtelierShaders.strokeActive = true` while a canvas stroke is active so dynamic uniform updates freeze immediately during drawing.
- **Android 9–12 (API 28–32):** `AtelierShaders` returns `null` cleanly; chrome falls back seamlessly to multi-stop 315° `LinearGradient` brass bevels (`AtelierChromeDrawable`), `ViewOutlineProvider` shadows, and cached `AtelierBlur` StackBlur bitmaps without frame drops or shader errors.

## Motion and interaction

- **Tactile Physics (`Springs.kt`):** Uses AndroidX `SpringAnimation` / `DynamicAnimation` with transient `View.LAYER_TYPE_HARDWARE` applied strictly while a spring is active (released back to `LAYER_TYPE_NONE` on settle/detach) for zero idle memory overhead:
  - Button/pill press feedback & Z-axis lift: physical `0.95f` scale down + `-2dp` `translationZ` drop (`PRESS_SCALE`, `PRESS_Z_DROP_DP`) on `ACTION_DOWN` + `CLOCK_TICK` haptic, crisp `0.68f` damping spring rebound to `restZ` (`setRestTranslationZ`, `springTranslationZ`) on release, and `+2dp` elevated `translationZ` on active tools.
  - Anchor-vector popovers & panels (`showPopFromAnchor`): spring scale/alpha/translation from the triggering toolbar button (`FloatingPanel.show(anchor)`), fully interruptible when switching tools rapidly.
  - Tool icon nudges (`nudgeIcon`: `TILT`, `SPIN_CCW`, `SPIN_CW`, `PULSE`), tint crossfade (`crossfadeTint`, `170ms`), dock collapse springs, staggered card/menu entrances (`staggeredEntrance`, `35ms` step), and zoom-level crossing highlight pulses (`ZoomableCanvasView`).
- **Backdrop Scheduling & Zero Canvas Cost:**
  - Display-synchronized scheduling, capped at roughly 30 updates/second for full-page backdrops and 15 for subdued surfaces.
  - Hidden, detached, and unfocused backgrounds cancel callbacks immediately. Decorative backdrop views neither accept touch nor receive accessibility focus.
  - Active stylus/touch drawing pauses ambient backdrop animation via `setMotionPaused(true)` so frame pacing remains uninterrupted during strokes.
  - **Reduce Motion & Battery Saver (`Springs.enabled()`):** When `ValueAnimator.areAnimatorsEnabled()` is false (`ANIMATOR_DURATION_SCALE = 0`) or Battery Saver is active, ambient particles freeze into a still frame and all `Springs` transitions snap instantaneously to target states.
  - Decorative particles and impasto paint never render into drawing exports (`RetainedTileCache` / PNG / `.zoomart`).

## Earlier theme verification

255 local tests pass, including a new visible/paused/hidden/detached motion scheduling regression. Debug lint and optimized release assembly pass. Eight tablet instrumentation tests passed with the theme; the final renderer also passed all seven functional device smoke tests. Captures are in the ignored local device-evidence folder; they may contain private drawings.

The title, layer panel and dock have been visually checked on the Galaxy Tab S9 FE. Ambient animation adds rendering work and is intentionally reduced around drawing controls. This does not resolve the separate dense-document performance limitations recorded in RELEASE_HARDENING.md.

A short unrecorded title sample before particle batching measured 22 ms median / 24 ms p95 versus 26 / 36 ms earlier. Android still reported missed display deadlines at the tablet refresh rate; this ambient effect is capped below display refresh and is not certified as a full-refresh-rate animation. Final particle batching further reduces command count but has no separate timing claim.

## Current panel behavior and verification

Pen contact closes floating tool panels immediately and cancels their animations. Explicitly dismissed panels ignore automatic hide/restore calls until reopened. Dock auto-hide remains independent. The offline User Guide uses a static background for reading.

The earlier specialty-brush snapshot passed 259 local tests, debug/release APK assembly and debug lint. Tablet checks confirmed panel dismissal after the idle delay, the brush picker and Star chain preview. Earlier theme instrumentation results above were not rerun in this snapshot. See [release hardening](RELEASE_HARDENING.md) for unresolved performance and accessibility work.

## Workspace update — 30 October 2026

The dock now supports a remembered collapsed state, with Hide tools / Show tools distinct from temporary auto-hide. Gallery cards use pale surfaces with real artwork thumbnails and readable names/dates; export dialogs use real framing previews, not decorative backgrounds. Symmetry guides appear only on the editing canvas. The latest verification is 267 local tests and nine isolated tablet smoke tests, debug/release APK builds and debug lint. See [workspace tools](WORKSPACE_TOOLS.md) for details; earlier counts above remain historical.

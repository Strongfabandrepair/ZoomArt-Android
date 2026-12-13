# ZoomArt-Android — Hands-On S Pen Dual-Device QA Checklist

> **Suggested Repo Path:** `docs/qa/s_pen_dual_device_checklist.md`  
> Manual hardware ergonomics, customizable HUD, zoom pipeline, and durability sign-off for **Galaxy Tab S9 FE** and **Galaxy Note 8**.

---

## Session Metadata

| Field | Value |
| :--- | :--- |
| **Branch / Commit SHA** | `main` (`023f785` baseline; Tab S9 FE QA fixes applied on `main`) |
| **Test Date** | `2026-12-13` |
| **Tester(s)** | `ImDaTmOm89` |
| **Build Variant** | `[ ] Debug` &nbsp; `[✔️] Release` |
| **Galaxy Tab S9 FE (ADB Serial / OS)** | `R52X200E6LK` · Android 16 |
| **Galaxy Note 8 (ADB Serial / OS)** | `ce081718958624350c7e` · Android 9 Pie (API 28) |

---

## Hardware Pre-Flight Notes (EMR Digitizer Behavior)

> **Important:** Both devices use battery-free passive EMR S Pens (neither supports Bluetooth Air Actions). Barrel-button shortcuts only register while the nib is hovering inside the digitizer field—do not debug remote clicks away from the screen. Remove any third-party magnetic folio case on the Tab S9 FE before flagging cursor drift near screen edges, as case magnets warp EMR fields.

- [✔️] Both devices connected via USB and verified via `adb devices -l`
- [✔️] Latest APK installed on both devices (`adb -s <SERIAL> install -r app/build/outputs/apk/debug/app-debug.apk`)
- [✔️] Magnetic folio/case removed from Galaxy Tab S9 FE (if applicable)

### Target Device Matrix

| Device | Hardware & OS Baseline | Primary QA Stress Focus |
| :--- | :--- | :--- |
| **Galaxy Tab S9 FE** | Android 16, wide tablet canvas, passive EMR S Pen (4,096 pressure levels, tilt, Air View hover) | Multi-panel ergonomics, tilt/azimuth brush shading, split-screen reclamping, heavy 5,000-stroke panning and zooming |
| **Galaxy Note 8** | Android 9 Pie (API 28) official max, narrow 6.3" QHD+ display, 6 GB RAM, 4,096-level 0.7 mm S Pen | Compact-width top pill overflow, legacy system-bar insets, tight `RetainedTileCache` memory pressure and eviction |

---

## 1. S Pen Feel, Palm Rejection & Brush Dynamics

*Run on both devices starting with a fresh canvas. Verify natural stylus latency and clean palm/finger transitions.*

| ID | Test Case & Expected Behavior | Tab S9 FE | Note 8 | Notes / Defect |
| :--- | :--- | :---: | :---: | :--- |
| **1.1** | **Hover cursor accuracy:** Move S Pen ~5 mm above the canvas, top pill, and Lagoon. Hover reticle tracks smoothly with zero offset jump when nib touches glass. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **1.2** | **Pressure curve range:** Sketch with HB Pencil and Inking Pen from feather-light touch to firm press. Smooth width/opacity taper with no ink blob at stroke start or lift. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **1.3** | **Tilt & azimuth shading** *(Tab Primary)*: Angle S Pen to ~30° with Charcoal or Pastel. Stroke width and grain respond fluidly to tilt without jittering or snapping back to 90°. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **1.4** | **Barrel button while hovering:** Hover nib inside digitizer range and hold the side button. Mapped action (eraser/eyedropper/shortcut) triggers cleanly without invoking Samsung Air Command over ZoomArt. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **1.5** | **Palm rejection + pinch-zoom handoff:** Rest palm firmly on glass while drawing, lift pen, then two-finger pinch-zoom/rotate. Zero stray palm dots and zero stuck strokes across transitions. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **1.6** | **Copic glaze & dual-texture rendering:** Layer overlapping strokes with Copic Blending Marker and textured Wet Oil brush. Glaze builds smoothly without banding or hard square stamp artifacts. | `[ ] P` `[✔️] F` | `[ ] P` `[ ] F` | **Fixed on `main` (pending S Pen re-check):** stroke-level world-space `DST_IN` grain masking, band-free Copic glaze layer compositing, rounded chisel dab geometry, and seamless canvas weave. |

---

## 2. Top Pill, Quick Tools & Customizable HUDs

*Validate layout and persistence on Tab S9 FE first, then verify compact-width behavior on Galaxy Note 8.*

| ID | Test Case & Expected Behavior | Tab S9 FE | Note 8 | Notes / Defect |
| :--- | :--- | :---: | :---: | :--- |
| **2.1** | **Restored default top pill:** Launch fresh or reset HUD defaults. Verify **Undo**, **Redo**, and **Select** appear directly in the default top pill without scrolling or opening a drawer. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **2.2** | **Quick Tools & Favorites popover:** Tap the top-pill brush/tool button. Opens the compact Quick Tools popover—not the redundant full Brush Studio modal. Secondary Brush Studio link works if tapped. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **2.3** | **Recent & frequent tool tracking:** Draw with 5–6 distinct brushes across categories, then reopen Quick Tools. Used tools populate the Recent/Frequent shelf in sensible order. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **2.4** | **Pinned favorites persistence:** Pin 3 favorite brushes, reorder them, switch tools, and tap each pin. Force-close ZoomArt from Recents, relaunch, and confirm pins and order persist. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **2.5** | **HUD vs. Modal customization & ordering:** Open Toolbar Customization. Move one HUD item into modal/overflow, promote one modal action onto the HUD, and reorder two items. Live HUD updates immediately and survives relaunch. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **2.6** | **Lockout guard & Reset to Defaults:** Attempt to hide all toolbar actions. App blocks hiding Settings/HUD restore path. Tap **Reset to Defaults** and verify clean restoration across all toolbars. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |

---

## 3. Lagoon, Brush Puck & Gesture Isolation

*Verify strict touch isolation inside `OverlayLayer` between floating HUD controls and the infinite-zoom canvas.*

| ID | Test Case & Expected Behavior | Tab S9 FE | Note 8 | Notes / Defect |
| :--- | :--- | :---: | :---: | :--- |
| **3.1** | **Lagoon tap vs. flick gestures:** Tap each of the 6 bottom-left Lagoon wedges to open sub-menus, then test quick press-drag-release flicks. Touches outside the quarter-circle arc pass straight through to the canvas. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **3.2** | **Left-handed Lagoon mirror:** Toggle Lagoon anchor to bottom-right in Settings. Wedge hit-testing aligns cleanly with mirrored visuals and stays accessible when fullscreen UI toggle is active. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **3.3** | **Brush Puck scrubbing & tap toggle:** Drag horizontally on Puck for Size (live center radius preview updates smoothly), drag vertically for Opacity, and center-tap to toggle active brush / eraser. Verify Color Puck mode scrubbing. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **3.4** | **Strict canvas bleed isolation:** Drag floating panels, scrub sliders in Brush Studio / Layers, and tap close to HUD borders with the S Pen. Zero unintended ink strokes appear on the canvas underneath. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |

---

## 4. Zoom Smoothness, Deep Levels & Memory Pressure

*Target validation for the async/budgeted tile rasterization upgrade and deep-zoom precision fixes.*

| ID | Test Case & Expected Behavior | Tab S9 FE | Note 8 | Notes / Defect |
| :--- | :--- | :---: | :---: | :--- |
| **4.1** | **Scale-bucket transition smoothness:** Load a dense scene (1,000+ strokes, then 5,000 dual-texture/glaze strokes). Rapidly pinch-zoom across multiple scale buckets. Rescaled fallback tiles appear immediately and sharpen asynchronously—no 1-second stalls. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **4.2** | **Deep-zoom precision & bookmark flight:** Zoom continuously down 15+ levels, sketch fine detail strokes, save a bookmark, zoom fully out, and fly back. Logarithmic interpolation completes smoothly with zero coordinate drift or snapping. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **4.3** | **Low-memory tile eviction & recovery** *(Note 8 Focus)*: With a heavy multi-layer document open, switch to Chrome and YouTube for 15 seconds, then return to ZoomArt. Tiles rebuild cleanly after `onTrimMemory` with no black tiles, missing layers, or OOM crash. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |

---

## 5. Form-Factor, Durability & Accessibility Stress Tests

*Verify multi-window reclamping, crash recovery via `SessionJournal`, and large-font/RTL resilience.*

| ID | Test Case & Expected Behavior | Tab S9 FE | Note 8 | Notes / Defect |
| :--- | :--- | :---: | :---: | :--- |
| **5.1** | **Portrait & landscape clamping** *(Note 8 Focus)*: Rotate device repeatedly with panels open. Top pill, Lagoon, and Brush Puck reclamp cleanly inside status/navigation bars without clipping off-screen. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **5.2** | **Split-screen & divider resize** *(Tab Focus)*: Launch ZoomArt in 50/50 split-screen alongside another app and drag the divider narrower/wider. All floating panels reclamp gracefully without stranding off-canvas. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **5.3** | **Process-death journal durability:** Draw 10 fast strokes on a test file, then immediately swipe ZoomArt out of Recents without manually saving. Relaunch and verify `SessionJournal` recovers all strokes cleanly. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |
| **5.4** | **Max font scale & RTL spot-check:** Set system font size to max (or Arabic RTL on one device) and open Quick Tools popover and Toolbar Customization sheet. Zero clipped labels, overlapping controls, or unreachable buttons. | `[✔️] P` `[ ] F` | `[ ] P` `[ ] F` | |

---

## 6. Zoom Frame-Profile Benchmark Comparison

*Record post-refactor `DrawingFrameProfileTest` / `ZoomArtFrames` p50 & p95 frame times against the pre-async-tiling Tab S9 FE baseline.*

| Benchmark Workload | Pre-Refactor Tab Baseline (p50 / p95) | New Tab S9 FE (p50 / p95) | New Galaxy Note 8 (p50 / p95) |
| :--- | :--- | :--- | :--- |
| **1,000** strokes / 40,000 pts (hw pan/zoom) | `9.64–12.86 ms` / `65.18–70.92 ms` | `6.92 ms` / `10.08 ms` | `7.00 ms` / `14.88 ms` |
| **10,000** strokes / 400,000 pts (hw pan/zoom) | `6.46–8.88 ms` / `12.48–18.38 ms` | `5.51 ms` / `9.29 ms` | `6.98 ms` / `14.63 ms` |
| **1,000** mixed dual-texture/glaze strokes | `5.59–5.90 ms` / `10.23–10.40 ms` | `6.58 ms` / `9.30 ms` | `7.92 ms` / `13.96 ms` |
| **5,000** mixed dual-texture/glaze strokes | `8.37–8.74 ms` / `1,162.35–1,168.45 ms` | `8.23 ms` / `11.75 ms` | `3.89 ms` / `5.04 ms` |

### Quick Instrumentation Commands

```powershell
# List connected device serials
adb devices -l

# Install & run full instrumentation suite on a target device
adb -s <SERIAL> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <SERIAL> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <SERIAL> shell am instrument -w com.example.zoomart.test/androidx.test.runner.AndroidJUnitRunner
```

---

## 7. Observed Defects & Final Release Sign-Off

### Issues, Edge Cases, or Polish Follow-Ups

- **Implemented:** while zooming in the hb pencils and other brushes show circles even when scatter is all the way down to 0
  - *Resolution:* Added a continuous variable-width vector ribbon path (`buildDynamicOutlinePath`) for zero/low-scatter round brushes, replaced hardcoded world-space stamp radius/spacing clamps with `passScale`-aware minimums, and defaulted `HB Pencil` `scatterWorld` to `0f`.
- **Implemented:** if vertical option for the dock in settings is going to be a option the look needs to be polished, wrap the hide tools button and the card should be responsive so it scales to fit the number of buttons displayed and needs to stop after the last button without extra empty space. Also the left floating toolbar needs to be able to be repositioned in the view window.
  - *Resolution:* Wrapped `Hide tools` / `Show tools` (2-line max) and styled the vertical dock toggle, replaced the fixed `0.62 * height` container with a content-hugging `ScrollView` capped by `HudResponsivePolicy.maxVerticalDockStripHeightPx`, removed trailing empty space, and rebuilt the dock automatically when orientation changes in Settings. Added a top grip handle to `LeftBrushPaletteView` with drag repositioning, `SharedPreferences` position persistence (`left_palette_x` / `left_palette_y`), viewport clamping, and automatic leftward drawer flip when placed on the right half.
- **Implemented:** after first time being saved manually the 15s autosave needs to be stored in same location so nothing gets lost.
  - *Resolution:* Linked `AppSettings.getActiveProjectPath` on first manual save (Studio `Save copy` or Lagoon `File -> Save Session` / flick) and when opening a library project; `MainActivity` 15s autosave and pause saves now update that linked project file alongside `zoomart_session.json`, while **Start New** or deleting/trashing the project clears the link.

### Overall Dual-Device Verdict

- [ ] **PASS** — Ready for `main` / Play Internal Track
- [✔️] **PASS w/ Minor Notes** — Non-blocking polish logged above (all 3 Section 7 items + 1.6 fixed on `main`; ready for S Pen re-check on Tab S9 FE and full Note 8 checklist run)
- [ ] **BLOCKED** — Critical regression found (do not ship)

**Sign-Off:** `ImDaTmOm89` &nbsp;|&nbsp; **Date:** `2026-12-13`

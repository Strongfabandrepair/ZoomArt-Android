# Documentation

## Current references

- [Hybrid Studio & Custom Brush Architecture](HYBRID_STUDIO.md) — Sketchbook Tablet + Pro HUD (Lagoon, Brush/Color Puck, Left Brush Palette, Top Pill with Undo/Redo/Select + Quick Tools & Favorites, 4-surface HUD customization), multi-window clamping/state restoration, async tile engine, and `StudioOverlayTokens`.
- [User guide](USER_GUIDE.md) — offline title-screen access in 4 locales (`en`, `es`, `fr`, `ar` RTL), Lagoon & Puck gestures, Quick Tools & Favorites, HUD customization, Custom Brush Studio, guides, symmetry, 11-mode layers, durable journals, and archive jobs.
- [Brush Studio & Atelier](BRUSH_ATELIER.md) — dual-texture stamp/grain LRU caches, Bezier stylus dynamics, retained tile caching, accessibility delegates, and panel lifecycle.
- [Workspace tools](WORKSPACE_TOOLS.md) — Top Pill + Quick Tools popover, 4-surface HUD customization, gallery/export previews, resumable `.zoomart` archive jobs, orphan cleanup, interactive drawing guides, predictive stroke, symmetry, flood fill, and stabilization.
- [Brand guide](BRAND_GUIDE.md) — orbital identity, palette, WCAG AA contrast tokens, semantic HUD overlay tokens, original vector icons and adaptive launcher.
- [Studio theme](STUDIO_THEME.md) — ambient animation and lifecycle behavior.
- [Release hardening](RELEASE_HARDENING.md) — implementation status, `326` passing unit tests across `42` suites, lint/release verification, async zoom-tiling & deep-zoom safeguard architecture, and dual-device USB verification checklist.
- [Repository README](../README.md) — setup, signing/build, and architecture overview.
- [Changelog](../CHANGELOG.md) — development snapshot history.

## Historical engineering notes

The P0–P4 phase documents, `SPEC.md`, `UI_OVERHAUL.md`, `UI_STYLE_SPEC.md`, `UI_FIX_PLAN.md`, `UI_REDESIGN_PLAN.md`, `UI_RESPONSIVENESS_BRANDING_PLAN.md`, `REVIEW_2026-10-18.md`, and `REVIEW_2026-10-29.md` explain earlier implementation phases and design iterations. They are historical records, not the current user interface specification. Names, version counts, menus and performance claims in those notes may have been superseded. Prefer the current references above for product behavior and release readiness.

Local device screenshots, recordings and artwork backups are deliberately not published in this documentation. The checked-in brand SVGs contain only original artwork created for the project.

## Current evidence

On branch `feat/hud-customization-and-async-zoom-tiling`, **`326` local unit & Robolectric tests across `42` suites**, `lintDebug`, `lintRelease`, `assembleDebug`, `assembleDebugAndroidTest`, `assembleRelease`, and `bundleRelease` pass with zero failures and zero lint errors (plus `-PrequireReleaseSigning=true` fast-fail verification). The offline guide is packaged in 4 locales (`USER_GUIDE.md`, `USER_GUIDE_es.md`, `USER_GUIDE_fr.md`, `USER_GUIDE_ar.md`) and checked alongside full resource parity (`524` strings + `2` arrays per locale). Physical USB dual-device execution (`13` tests across `DeviceSmokeTest` and `DrawingFrameProfileTest` on Samsung Galaxy Tab S9 FE and Galaxy Note 8) was run by the maintainer on both USB devices after the tile-cache fix (cache engaged on all workloads); results and one open `10,000`-stroke p50 follow-up are recorded in [Release hardening](RELEASE_HARDENING.md).

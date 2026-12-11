# Documentation

## Current references

- [Hybrid Studio & Custom Brush Architecture](HYBRID_STUDIO.md) — Sketchbook Tablet + Pro HUD (Lagoon, Brush/Color Puck, Left Brush Palette, condensed Top Pill), multi-window clamping/state restoration, Custom Brush Engine, and `StudioOverlayTokens`.
- [User guide](USER_GUIDE.md) — offline title-screen access, Lagoon & Puck gestures, Custom Brush Studio, 25 brush presets, guides, symmetry, 11-mode layers, durable journals, archive jobs, and localization.
- [Brush Studio & Atelier](BRUSH_ATELIER.md) — dual-texture stamp/grain LRU caches, Bezier stylus dynamics, retained tile caching, accessibility delegates, and panel lifecycle.
- [Workspace tools](WORKSPACE_TOOLS.md) — gallery/export previews, resumable `.zoomart` archive jobs, orphan cleanup, condensed top pill toolbar, interactive drawing guides, predictive stroke, symmetry, flood fill, and stabilization.
- [Brand guide](BRAND_GUIDE.md) — orbital identity, palette, WCAG AA contrast tokens, semantic HUD overlay tokens, original vector icons and adaptive launcher.
- [Studio theme](STUDIO_THEME.md) — ambient animation and lifecycle behavior.
- [Release hardening](RELEASE_HARDENING.md) — implementation status, 309 passing tests, lint/release verification, and external hardware/CI checklists.
- [Repository README](../README.md) — setup, signing/build, and architecture overview.
- [Changelog](../CHANGELOG.md) — development snapshot history.

## Historical engineering notes

The P0–P4 phase documents, `SPEC.md`, `UI_OVERHAUL.md`, `UI_STYLE_SPEC.md`, `UI_FIX_PLAN.md`, `UI_REDESIGN_PLAN.md`, `UI_RESPONSIVENESS_BRANDING_PLAN.md`, `REVIEW_2026-10-18.md`, and `REVIEW_2026-10-29.md` explain earlier implementation phases and design iterations. They are historical records, not the current user interface specification. Names, version counts, menus and performance claims in those notes may have been superseded. Prefer the current references above for product behavior and release readiness.

Local device screenshots, recordings and artwork backups are deliberately not published in this documentation. The checked-in brand SVGs contain only original artwork created for the project.

## Current evidence

The current release-hardening snapshot (Items 2–7 + condensed top pill) passes **309 local unit & Robolectric tests across 40 suites**, `lintDebug`, `lintRelease`, `assembleDebug`, `assembleDebugAndroidTest`, `assembleRelease`, and `bundleRelease` with zero failures or lint errors (plus `-PrequireReleaseSigning=true` guard verification). GitHub Actions CI run [48813286156](https://github.com/Strongfabandrepair/ZoomArt-Android/actions/runs/48813286156) (`verify`, `device-smoke (26)`, `device-smoke (36)`) and physical USB Samsung tablet `connectedDebugAndroidTest` (two full smoke + frame-profile runs) also passed cleanly. The offline guide is packaged directly from `USER_GUIDE.md` and checked by `UserGuideTest`. Manual S Pen/phone ergonomics, production upload-key provisioning, and Play internal-track testing remain recorded in [Release hardening](RELEASE_HARDENING.md).

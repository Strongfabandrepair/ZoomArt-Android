# Documentation

## Current references

- [Hybrid Studio & Custom Brush Architecture](HYBRID_STUDIO.md) — Sketchbook Tablet + Pro HUD (Lagoon, Brush/Color Puck, Left Brush Palette, Top Pill Toolbar), Custom Brush Engine, and `StudioOverlayTokens`.
- [User guide](USER_GUIDE.md) — offline title-screen access, Lagoon & Puck gestures, Custom Brush Studio, 25 brush presets, guides, symmetry, 11-mode layers, projects and exports.
- [Brush Studio & Atelier](BRUSH_ATELIER.md) — dual-texture stamp/grain pipeline, Bezier stylus dynamics, JSON preset schema, wet mix & glaze mode, and panel lifecycle.
- [Workspace tools](WORKSPACE_TOOLS.md) — gallery/export previews, collapsible top pill toolbar, interactive drawing guides, predictive stroke, radial/mirror symmetry, flood fill, and stabilization.
- [Brand guide](BRAND_GUIDE.md) — orbital identity, palette, semantic HUD overlay tokens, original vector icons and adaptive launcher.
- [Studio theme](STUDIO_THEME.md) — ambient animation and lifecycle behavior.
- [Release hardening](RELEASE_HARDENING.md) — implementation status, tests, profiling and remaining release gaps.
- [Repository README](../README.md) — setup, build and architecture overview.
- [Changelog](../CHANGELOG.md) — development snapshot history.

## Historical engineering notes

The P0–P4 phase documents, `SPEC.md`, `UI_OVERHAUL.md`, `UI_STYLE_SPEC.md`, `UI_FIX_PLAN.md`, `UI_REDESIGN_PLAN.md`, `UI_RESPONSIVENESS_BRANDING_PLAN.md`, `REVIEW_2026-10-18.md`, and `REVIEW_2026-10-29.md` explain earlier implementation phases and design iterations. They are historical records, not the current user interface specification. Names, version counts, menus and performance claims in those notes may have been superseded. Prefer the current references above for product behavior and release readiness.

Local device screenshots, recordings and artwork backups are deliberately not published in this documentation. The checked-in brand SVGs contain only original artwork created for the project.

## Current evidence

The latest Hybrid Studio & Custom Brush Engine snapshot passed **277 local unit & Robolectric tests** and `assembleDebug` with zero failures. Earlier on-device tablet smoke tests (9 isolated Galaxy Tab S9 FE smoke tests), release APK/bundle builds, and debug lint are recorded in [Release hardening](RELEASE_HARDENING.md) and remain to be rerun on physical hardware after this UI refactor. The offline guide is packaged directly from `USER_GUIDE.md` and checked by `UserGuideTest`.

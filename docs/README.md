# Documentation

## Current references

- [Hybrid Studio & Custom Brush Architecture](HYBRID_STUDIO.md) — Sketchbook Tablet + Pro HUD (Lagoon, Brush/Color Puck, Left Brush Palette, Top Pill with Undo/Redo/Select + Quick Tools & Favorites, 4-surface HUD customization), multi-window clamping/state restoration, async tile engine, and `StudioOverlayTokens`.
- [User guide](USER_GUIDE.md) — offline title-screen access in 4 locales (`en`, `es`, `fr`, `ar` RTL), Lagoon & Puck gestures, Quick Tools & Favorites, HUD customization, Custom Brush Studio, guides, symmetry, 11-mode layers, durable journals, and archive jobs.
- [Brush Studio & Atelier](BRUSH_ATELIER.md) — dual-texture stamp/grain LRU caches, Bezier stylus dynamics, retained tile caching, accessibility delegates, and panel lifecycle.
- [Workspace tools](WORKSPACE_TOOLS.md) — Top Pill + Quick Tools popover, 4-surface HUD customization, gallery/export previews, resumable `.zoomart` archive jobs, orphan cleanup, interactive drawing guides, predictive stroke, symmetry, flood fill, and stabilization.
- [Brand guide](BRAND_GUIDE.md) — Atelier Gold & Peacock Teal identity, palette, WCAG AA contrast tokens, spatial 3D lighting/Z-elevation rig, responsive brass chrome, 28 unified vector icons, Nano Banana 3 assets, and adaptive launcher.
- [Studio theme](STUDIO_THEME.md) — impasto obsidian backdrop, 3-plane Title parallax, cross-API StackBlur frosted card (`AtelierBlur`), API 33+ AGSL shaders (`AtelierShaders`) & Canvas fallback, spring physics (`Springs`), transient hardware layers, Reduce Motion, and lifecycle behavior.
- [Release hardening](RELEASE_HARDENING.md) — implementation status, `361` passing unit tests across `43` suites, lint/signed release verification, async zoom-tiling & deep-zoom safeguard architecture, and dual-device USB `DrawingFrameProfileTest`, `DeviceSmokeTest`, and Monkey verification results.
- [Dual-Device S Pen QA Checklist](qa/s_pen_dual_device_checklist.md) — Tab S9 FE & Note 8 hardware verification checklist and benchmark comparison.
- [Repository README](../README.md) — setup, signing/build, and architecture overview.
- [Changelog](../CHANGELOG.md) — development snapshot history.

## Historical engineering notes

The P0–P4 phase documents, `SPEC.md`, `UI_OVERHAUL.md`, `UI_STYLE_SPEC.md`, `UI_FIX_PLAN.md`, `UI_REDESIGN_PLAN.md`, `UI_RESPONSIVENESS_BRANDING_PLAN.md`, `REVIEW_2026-10-18.md`, and `REVIEW_2026-10-29.md` explain earlier implementation phases and design iterations. They are historical records, not the current user interface specification. Names, version counts, menus and performance claims in those notes may have been superseded. Prefer the current references above for product behavior and release readiness.

Local device screenshots, recordings and artwork backups are deliberately not published in this documentation. The checked-in brand SVGs contain only original artwork created for the project.

## Current evidence

On `main`, **`361` local unit & Robolectric tests across `43` suites**, `lintDebug`, `lintRelease`, and signed `assembleRelease` (`-PrequireReleaseSigning=true`) pass with zero failures and zero lint errors. The offline guide is packaged in 4 locales (`USER_GUIDE.md`, `USER_GUIDE_es.md`, `USER_GUIDE_fr.md`, `USER_GUIDE_ar.md`) and checked alongside full resource parity (`545` strings + `2` arrays per locale). Physical USB dual-device instrumentation (`DeviceSmokeTest` + `DrawingFrameProfileTest` on both API 36 AGSL and API 28 Canvas/StackBlur tiers), visual parity captures, and scoped 2,500-event Monkey verification (seed `20261214`, 0 crashes/ANRs, 100% SHA-256 artwork parity) on **Samsung Galaxy Tab S9 FE** and **Samsung Galaxy Note 8** are recorded in [Release hardening](RELEASE_HARDENING.md) and the [Dual-Device S Pen QA Checklist](qa/s_pen_dual_device_checklist.md).

<p align="center">
  <img src="docs/brand/zoomart-banner.jpg" alt="ZoomArt — A little mark. An endless world." width="100%" />
</p>

<p align="center">
  <a href="https://github.com/Strongfabandrepair/ZoomArt-Android/actions/workflows/android.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/Strongfabandrepair/ZoomArt-Android/android.yml?branch=main&label=CI&style=flat-square&color=88DFD0" alt="CI Status" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026%E2%80%9336)-C7A1FF?style=flat-square&logo=android&logoColor=111929" alt="Android API 26-36" />
  <img src="https://img.shields.io/badge/Kotlin-JDK%2017-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin / JDK 17" />
  <img src="https://img.shields.io/badge/Version-0.7.0%20(dev)-FFC38A?style=flat-square" alt="Version 0.7.0" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-F4F1FA?style=flat-square" alt="MIT License" />
  </a>
</p>

# ZoomArt

**A little mark. An endless world.**

ZoomArt is an Android drawing studio for pressure-sensitive ink, layered artwork, and exploring detail across nested zoom levels. Its orbital visual identity connects the animated welcome screen, Brush Atelier, floating controls, and searchable project library.

> **Development Status:** Currently **0.7.0** (pre-release) for **Android 8.0+ (API 26)**, targeting **API 36**. Deep zoom has resource and precision limits; imported images remain raster images.

---

## Start Here

- **[User Guide](docs/USER_GUIDE.md)** — drawing, navigation, all 24 brushes, projects, and exports (also bundled offline in the app).
- **[Documentation Index](docs/README.md)** — current references and historical implementation notes.
- **[Brand & Icon System](docs/BRAND_GUIDE.md)** — orbital palette, vector artwork, adaptive launcher, and icon catalog.
- **[Release Hardening](docs/RELEASE_HARDENING.md)** — measured performance, verification, and remaining release work.
- **[Changelog](CHANGELOG.md)** — development snapshot history.

---

## What Is Implemented

- **Pressure-Sensitive Drawing & Navigation:** Stylus drawing with optional finger drawing, smooth pan/pinch navigation, and cancellation rollback.
- **Brush Atelier (24 Built-in Brushes):** Labeled brush picker, live ink trials, Clear/Replay, personal presets, and pressure/stabilization controls. Specialty stamps include stars, leaves, and chisels; textures include charcoal grain, pastel dust, and ink spatter.
- **Drawing Aids & Collapsible Dock:** Remembered Hide/Show tools state in either dock orientation, view-centered mirror and four-way ink symmetry with grouped Undo, and Rope / Weighted / Finish stabilization.
- **Non-Intrusive Floating Panels:** Floating panels close immediately on stylus contact and stay closed until reopened, while the dock retains its separate automatic hide/restore behavior.
- **Offline User Guide:** Built into the title screen with Topics navigation, packaged directly from `docs/USER_GUIDE.md`.
- **Layers, Shapes & Selection Tools:** Multi-layer compositing, shape tools, image tracing, selections, swept vector erasing, bookmark flights, and undo/redo.
- **Searchable Studio Gallery:** Cached artwork thumbnails, modification dates, name search, and bounded pagination.
- **Resilient Project Storage:** Background session serialization with atomic replacement, named project checkpoints, recoverable trash, and portable `.zoomart` archives with image assets.
- **Exports:** PNG framing previews before saving, image thumbnails after export, and MP4 bookmark tours with poster frames where available.
- **Orbital Theme:** Reduced ambient motion on controls, system-animation and Battery Saver safeguards, and a consistent original 24-unit vector icon family.

---

## Brand & Visual Identity

<p align="center">
  <img src="docs/brand/zoomart-mark.svg" alt="ZoomArt Orbital Mark" width="96" />
</p>

ZoomArt's orbital mark pairs nested lavender (`#C7A1FF`) and teal (`#88DFD0`) depth rings with a warm copper (`#FFC38A`) drawing nib on a deep cosmic backdrop (`#111929`). All toolbar icons are original 24×24 rounded-stroke vectors authored for this project.

<details>
<summary>View Toolbar Icon Catalog</summary>
<p align="center">
  <img src="docs/brand/icon-catalog.svg" alt="ZoomArt Toolbar Icon Catalog" width="100%" />
</p>
</details>

See [docs/BRAND_GUIDE.md](docs/BRAND_GUIDE.md) for full palette tokens, launcher layers, and motion guidelines.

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

The 30 October workspace snapshot passed **267 local tests**, **9 isolated tablet smoke tests**, debug/release APK assembly, and debug lint with zero errors. Galaxy Tab S9 FE (Android 16) UI checks covered studio thumbnails, toolbar collapse/expand, drawing-aids navigation, and PNG framing preview. Regression tests cover symmetry grouping/cancellation, duplicate-axis suppression, smoothing modes, thumbnail caching, and toolbar recreation.

Release-bundle and release-lint results from earlier snapshots remain historical; production signing and remote CI execution remain unverified.

Dense drawings remain a performance concern: a 10,000-stroke workload improved substantially but still measured roughly 114–150 ms median frame duration in earlier device runs. Full localization, accessibility auditing, actual split-screen/phone coverage, process-death durability, and resumable archive operations remain unfinished. See [docs/RELEASE_HARDENING.md](docs/RELEASE_HARDENING.md) for details.

---

## Architecture

Kotlin model code stores geometry in a tree of local zoom-coordinate frames:

- `Camera` composes transforms between zoom levels.
- `StrokeIndex` narrows visible candidates for rendering and hit-testing.
- `ZoomableCanvasView` renders the scene and routes stylus/touch input.
- `DocumentCodec` and `DocumentValidation` handle persistence boundaries.
- `SessionWriter` manages queued background saves; `ProjectLibrary` manages checkpoints and `.zoomart` archives.
- Exporters reuse the scene renderer. UI panels live separately from the canvas so their animations do not trigger artwork repaints.

CI builds, tests, and lints the app, produces unsigned release artifacts, and defines API 26/36 emulator smoke jobs. Device captures, artwork backups, local build output, and machine configuration are excluded from Git.

---

## Contributing & Policies

- [Contributing Guide](CONTRIBUTING.md)
- [Security Policy](SECURITY.md)
- [Code of Conduct](CODE_OF_CONDUCT.md)
- [License (MIT)](LICENSE)

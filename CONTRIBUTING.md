# Contributing to ZoomArt

Thank you for your interest in contributing to **ZoomArt**!

## Development Setup

- **JDK**: 17
- **Android SDK**: API 36 (minimum supported: Android 8.0 / API 26)
- **Build system**: Checked-in Gradle wrapper (`./gradlew` on macOS/Linux, `.\gradlew.bat` on Windows)

Configure your Android SDK path via `ANDROID_HOME` / `ANDROID_SDK_ROOT` or a local `local.properties` file (never commit `local.properties` or signing keys).

## Making Changes

1. Fork the repository and create a feature or fix branch from `main`.
2. Keep changes focused and follow the existing Kotlin code style and architecture (see [README.md](README.md#architecture)).
3. If you modify UI or branding assets, review [docs/BRAND_GUIDE.md](docs/BRAND_GUIDE.md) and [docs/STUDIO_THEME.md](docs/STUDIO_THEME.md) so icons, colors, and motion safeguards stay consistent.
4. Update documentation (`docs/USER_GUIDE.md`, `CHANGELOG.md`, etc.) when user-facing behavior changes. Note that `docs/USER_GUIDE.md` is packaged directly into the APK as the offline guide.

## Verification

Before opening a pull request, run the local unit tests, build, and lint checks:

```bash
./gradlew testDebugUnitTest assembleDebug lintDebug --console=plain
```

On Windows PowerShell:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug lintDebug --console=plain
```

## Pull Requests

- Provide a clear summary of what changed and why.
- Include test results (and device/emulator details if UI or stylus behavior was tested).
- Do not commit build logs, local screenshots, private artwork backups, or machine-specific configuration.
